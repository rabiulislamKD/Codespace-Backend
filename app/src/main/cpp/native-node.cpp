#include <jni.h>
#include <node.h>
#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>
#include <thread>
#include <algorithm>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <signal.h>
#include <sys/types.h>

namespace node { int Start(int argc, char* argv[]); }

static std::mutex g_node_start_mutex;
static constexpr size_t kMaxCapturedOutput = 1500000;
static const char kTruncatedNotice[] = "\n[CodeSpace: Node output truncated at 1.5 MB]\n";

static bool read_java_string(JNIEnv* env, jstring value, std::string& out) {
    if (value == nullptr) return false;
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return false;
    out.assign(chars);
    env->ReleaseStringUTFChars(value, chars);
    return true;
}

static void write_all_best_effort(int fd, const char* data, size_t size) {
    size_t offset = 0;
    while (offset < size) {
        const ssize_t n = write(fd, data + offset, size - offset);
        if (n > 0) { offset += static_cast<size_t>(n); continue; }
        if (n < 0 && errno == EINTR) continue;
        break;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_codespace_android_NodeRuntimeService_nativeStartNode(
        JNIEnv* env, jobject /* service */, jobjectArray jargs,
        jstring jcwd, jstring jhome, jstring jtmp, jstring jlog, jstring jstatus, jstring jhook, jstring jnode_executable) {
    std::unique_lock<std::mutex> guard(g_node_start_mutex, std::try_to_lock);
    if (!guard.owns_lock()) return 75; // one node::Start per service process

    std::string cwd, home, tmp, log_path, status_path, hook_path, node_executable;
    if (!read_java_string(env, jcwd, cwd) || !read_java_string(env, jhome, home) ||
        !read_java_string(env, jtmp, tmp) || !read_java_string(env, jlog, log_path) ||
        !read_java_string(env, jstatus, status_path) || !read_java_string(env, jhook, hook_path) ||
        !read_java_string(env, jnode_executable, node_executable)) return 64;
    if (cwd.empty() || home.empty() || tmp.empty() || log_path.empty() || status_path.empty() || hook_path.empty()) return 64;

    const jsize count = env->GetArrayLength(jargs);
    if (count < 1 || count > 80) return 64;
    std::vector<std::string> storage;
    storage.reserve(static_cast<size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(jargs, i));
        std::string value;
        if (!read_java_string(env, item, value)) return 64;
        env->DeleteLocalRef(item);
        if (value.size() > 4096 || value.find('\0') != std::string::npos) return 64;
        storage.push_back(std::move(value));
    }
    std::vector<char*> argv;
    argv.reserve(storage.size() + 1);
    for (auto& value : storage) argv.push_back(value.data());
    argv.push_back(nullptr);

    // Give the Node runtime a dedicated process group. Non-detached Node child
    // processes inherit it, allowing Stop/timeout to terminate the complete
    // process tree without touching the main CodeSpace UI process.
    if (getpgrp() != getpid() && setpgid(0, 0) != 0 && getpgrp() != getpid()) return 76;

    // Node mobile reads these settings during bootstrap. Use only app-owned paths.
    setenv("HOME", home.c_str(), 1);
    setenv("TMPDIR", tmp.c_str(), 1);
    setenv("NODE_COMPILE_CACHE", (tmp + "/codespace-node-cache").c_str(), 1);
    setenv("NODE_COMPILE_CACHE_PORTABLE", "1", 1);
    setenv("UV_THREADPOOL_SIZE", "4", 1);
    const std::string node_options = std::string("--require=") + hook_path + " --max-old-space-size=384";
    setenv("NODE_OPTIONS", node_options.c_str(), 1);
    setenv("CODESPACE_NODE_STATUS", status_path.c_str(), 1);
    setenv("CODESPACE_NODE_EXECUTABLE", node_executable.c_str(), 1);
    setenv("CODESPACE_NODE_SHELL", "/system/bin/sh", 1);
    if (chdir(cwd.c_str()) != 0) return 72;

    const int output_fd = open(log_path.c_str(), O_CREAT | O_WRONLY | O_TRUNC | O_CLOEXEC, S_IRUSR | S_IWUSR);
    if (output_fd < 0) return 73;
    int output_pipe[2] = {-1, -1};
    if (pipe(output_pipe) != 0) { close(output_fd); return 74; }

    const int old_out = dup(STDOUT_FILENO);
    const int old_err = dup(STDERR_FILENO);
    if (old_out < 0 || old_err < 0 || dup2(output_pipe[1], STDOUT_FILENO) < 0 || dup2(output_pipe[1], STDERR_FILENO) < 0) {
        if (old_out >= 0) { dup2(old_out, STDOUT_FILENO); close(old_out); }
        if (old_err >= 0) { dup2(old_err, STDERR_FILENO); close(old_err); }
        close(output_pipe[0]); close(output_pipe[1]); close(output_fd);
        return 74;
    }
    close(output_pipe[1]);
    setvbuf(stdout, nullptr, _IONBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);

    std::thread capture_thread;
    try {
        capture_thread = std::thread([read_fd = output_pipe[0], output_fd]() {
            char buffer[8192];
            size_t saved = 0;
            bool truncated = false;
            for (;;) {
                const ssize_t n = read(read_fd, buffer, sizeof(buffer));
                if (n > 0) {
                    const size_t available = kMaxCapturedOutput - saved;
                    const size_t keep = std::min(static_cast<size_t>(n), available);
                    if (keep > 0) {
                        write_all_best_effort(output_fd, buffer, keep);
                        saved += keep;
                    }
                    if (keep < static_cast<size_t>(n)) truncated = true;
                    continue; // keep draining even when the on-disk limit is reached
                }
                if (n < 0 && errno == EINTR) continue;
                break;
            }
            if (truncated) write_all_best_effort(output_fd, kTruncatedNotice, sizeof(kTruncatedNotice) - 1);
            close(read_fd);
            close(output_fd);
        });
    } catch (...) {
        dup2(old_out, STDOUT_FILENO); dup2(old_err, STDERR_FILENO);
        close(old_out); close(old_err); close(output_pipe[0]); close(output_fd);
        return 74;
    }

    const int result = node::Start(count, argv.data());
    fflush(stdout);
    fflush(stderr);
    dup2(old_out, STDOUT_FILENO);
    dup2(old_err, STDERR_FILENO);
    close(old_out);
    close(old_err);
    capture_thread.join();
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_codespace_android_NodeRuntimeService_nativeStopNodeProcessGroup(JNIEnv*, jobject) {
    const pid_t group = getpid();
    if (getpgrp() != group) return -EPERM;
    if (kill(-group, SIGKILL) != 0 && errno != ESRCH) return -errno;
    return 0;
}
