#include <jni.h>
#include <pty.h>
#include <termios.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <sys/types.h>
#include <sys/prctl.h>
#include <signal.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <string.h>
#include <stdlib.h>
#include <stdio.h>
#include <limits.h>
#include <time.h>

// Keep this JNI library independent of libc++_shared.so. CodeSpace ships other
// native libraries (including Node) that share the app's pinned C++ runtime.
// This file intentionally uses only JNI and Android/POSIX C APIs.
namespace {
constexpr int kStillRunning = (-2147483647 - 1);
constexpr size_t kMaxPathBytes = 4096;
constexpr size_t kMaxEnvBytes = 65536;
constexpr size_t kMaxEnvLineBytes = 8192;
constexpr size_t kMaxReadBytes = 32768;
constexpr size_t kMaxWriteBytes = 16384;

int clamp_int(int value, int low, int high) {
    return value < low ? low : (value > high ? high : value);
}

char* copy_jstring(JNIEnv* env, jstring input, size_t max_bytes, bool allow_empty) {
    if (!input) return nullptr;
    const jsize length = env->GetStringUTFLength(input);
    if (length < 0 || static_cast<size_t>(length) > max_bytes || (!allow_empty && length == 0)) return nullptr;
    const char* raw = env->GetStringUTFChars(input, nullptr);
    if (!raw) return nullptr;
    char* copy = static_cast<char*>(malloc(static_cast<size_t>(length) + 1));
    if (copy) {
        memcpy(copy, raw, static_cast<size_t>(length));
        copy[length] = '\0';
    }
    env->ReleaseStringUTFChars(input, raw);
    return copy;
}

char* make_env_entry(const char* key, const char* value) {
    if (!key || !value) return nullptr;
    const size_t key_length = strlen(key);
    const size_t value_length = strlen(value);
    if (key_length > kMaxEnvLineBytes || value_length > kMaxEnvLineBytes ||
        key_length + value_length + 2 > kMaxEnvLineBytes) return nullptr;
    char* entry = static_cast<char*>(malloc(key_length + value_length + 2));
    if (!entry) return nullptr;
    memcpy(entry, key, key_length);
    entry[key_length] = '=';
    memcpy(entry + key_length + 1, value, value_length + 1);
    return entry;
}

jintArray make_start_result(JNIEnv* env, jint master_fd, jint child_pid, jint error_number) {
    const jint values[3] = {master_fd, child_pid, error_number};
    jintArray result = env->NewIntArray(3);
    if (result) env->SetIntArrayRegion(result, 0, 3, values);
    return result;
}

int decoded_status(int status) {
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return 255;
}

int64_t monotonic_ns() {
    struct timespec value{};
    if (clock_gettime(CLOCK_MONOTONIC, &value) != 0) return -1;
    return static_cast<int64_t>(value.tv_sec) * 1000000000LL + value.tv_nsec;
}

int wait_until(pid_t pid, int timeout_ms) {
    if (pid <= 0) return -EINVAL;
    const int64_t started = monotonic_ns();
    if (started < 0) return -errno;
    const int64_t deadline = started + static_cast<int64_t>(timeout_ms < 0 ? 0 : timeout_ms) * 1000000LL;
    for (;;) {
        int status = 0;
        const pid_t result = waitpid(pid, &status, WNOHANG);
        if (result == pid) return decoded_status(status);
        if (result < 0) {
            if (errno == EINTR) continue;
            return -errno;
        }
        const int64_t now = monotonic_ns();
        if (now < 0) return -errno;
        if (now >= deadline) return kStillRunning;
        struct timespec pause_time{};
        pause_time.tv_sec = 0;
        pause_time.tv_nsec = 20000000L;
        while (nanosleep(&pause_time, &pause_time) != 0 && errno == EINTR) {}
    }
}

void signal_group(pid_t pid, int signal_number) {
    if (pid <= 0) return;
    if (kill(-pid, signal_number) != 0 && errno != ESRCH) kill(pid, signal_number);
}

void free_start_buffers(char* cwd, char* home, char* tmp, char* shell, char* extra_env,
                        char** envp, size_t extra_count, size_t env_count) {
    if (envp) {
        for (size_t index = extra_count; index < env_count; ++index) free(envp[index]);
        free(envp);
    }
    free(cwd);
    free(home);
    free(tmp);
    free(shell);
    free(extra_env);
}
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_codespace_android_NativePty_startWithEnv(JNIEnv* env, jobject, jstring jcwd, jstring jhome,
                                                   jstring jtmp, jstring jshell, jint cols, jint rows,
                                                   jstring jextraEnv) {
    char* cwd = copy_jstring(env, jcwd, kMaxPathBytes, false);
    char* home = copy_jstring(env, jhome, kMaxPathBytes, false);
    char* tmp = copy_jstring(env, jtmp, kMaxPathBytes, false);
    char* shell = copy_jstring(env, jshell, kMaxPathBytes, false);
    char* extra_env = copy_jstring(env, jextraEnv, kMaxEnvBytes, true);
    if (!cwd || !home || !tmp || !shell || !extra_env || shell[0] != '/') {
        free_start_buffers(cwd, home, tmp, shell, extra_env, nullptr, 0, 0);
        return make_start_result(env, -1, -1, EINVAL);
    }

    // Build a fresh environment. Never inherit provider keys or other app-process secrets.
    size_t env_capacity = 1;
    for (const char* cursor = extra_env; *cursor; ++cursor) if (*cursor == '\n') ++env_capacity;
    char** envp = static_cast<char**>(calloc(env_capacity + 7, sizeof(char*)));
    if (!envp) {
        free_start_buffers(cwd, home, tmp, shell, extra_env, nullptr, 0, 0);
        return make_start_result(env, -1, -1, ENOMEM);
    }

    size_t env_count = 0;
    size_t extra_count = 0; // Initial entries point into extra_env, not heap allocations.
    char* native_tools_bin = nullptr;
    char* cursor = extra_env;
    while (*cursor) {
        char* line_end = strchr(cursor, '\n');
        if (line_end) *line_end = '\0';
        const size_t line_length = strlen(cursor);
        if (line_length > 0 && line_length <= kMaxEnvLineBytes && strchr(cursor, '=') &&
            strncmp(cursor, "PATH=", 5) != 0) {
            envp[env_count++] = cursor;
            constexpr char tools_key[] = "CODESPACE_TOOLS_BIN=";
            if (!native_tools_bin && strncmp(cursor, tools_key, sizeof(tools_key) - 1) == 0) {
                native_tools_bin = cursor + sizeof(tools_key) - 1;
            }
        }
        if (!line_end) break;
        cursor = line_end + 1;
    }

    extra_count = env_count;
    char* home_entry = make_env_entry("HOME", home);
    char* tmp_entry = make_env_entry("TMPDIR", tmp);
    char* pwd_entry = make_env_entry("PWD", cwd);
    char* term_entry = make_env_entry("TERM", "xterm-256color");
    char* color_entry = make_env_entry("COLORTERM", "truecolor");
    char shell_dir[kMaxPathBytes + 1];
    const char* shell_slash = strrchr(shell, '/');
    if (!shell_slash) {
        memcpy(shell_dir, "/system/bin", sizeof("/system/bin"));
    } else {
        size_t directory_length = shell_slash == shell ? 1 : static_cast<size_t>(shell_slash - shell);
        if (directory_length > kMaxPathBytes) directory_length = kMaxPathBytes;
        memcpy(shell_dir, shell, directory_length);
        shell_dir[directory_length] = '\0';
    }
    const char* tools_prefix = native_tools_bin && native_tools_bin[0] ? native_tools_bin : "";
    const char* tools_separator = tools_prefix[0] ? ":" : "";
    const size_t path_capacity = strlen(tools_prefix) + strlen(tools_separator) + strlen(shell_dir) +
        sizeof(":/system/bin:/system/xbin:/apex/com.android.runtime/bin") + 1;
    char* path_value = static_cast<char*>(malloc(path_capacity));
    if (path_value) {
        snprintf(path_value, path_capacity, "%s%s%s:/system/bin:/system/xbin:/apex/com.android.runtime/bin",
                 tools_prefix, tools_separator, shell_dir);
    }
    char* path_entry = path_value ? make_env_entry("PATH", path_value) : nullptr;
    free(path_value);

    if (!home_entry || !tmp_entry || !pwd_entry || !term_entry || !color_entry || !path_entry) {
        free(home_entry); free(tmp_entry); free(pwd_entry); free(term_entry); free(color_entry); free(path_entry);
        free_start_buffers(cwd, home, tmp, shell, extra_env, envp, extra_count, env_count);
        return make_start_result(env, -1, -1, ENOMEM);
    }
    envp[env_count++] = home_entry;
    envp[env_count++] = tmp_entry;
    envp[env_count++] = pwd_entry;
    envp[env_count++] = term_entry;
    envp[env_count++] = color_entry;
    envp[env_count++] = path_entry;
    envp[env_count] = nullptr;

    const char* shell_slash_again = strrchr(shell, '/');
    char* shell_name = const_cast<char*>(shell_slash_again ? shell_slash_again + 1 : shell);
    char interactive_flag[] = "-i";
    char* shell_argv[] = {shell_name, interactive_flag, nullptr};
    char linker_path[] = "/system/bin/linker64";
    char linker_name[] = "linker64";
    char* linker_argv[] = {linker_name, shell, interactive_flag, nullptr};
    const bool use_android_linker = strcmp(shell_name, "bash") == 0;
    long max_fd = sysconf(_SC_OPEN_MAX);
    if (max_fd < 256) max_fd = 256;
    if (max_fd > 8192) max_fd = 8192;

    struct winsize size{};
    size.ws_col = static_cast<unsigned short>(clamp_int(cols, 20, 300));
    size.ws_row = static_cast<unsigned short>(clamp_int(rows, 5, 120));
    const pid_t expected_parent = getpid();
    int master = -1;
    const pid_t pid = forkpty(&master, nullptr, nullptr, &size);
    if (pid < 0) {
        const int error_number = errno;
        free_start_buffers(cwd, home, tmp, shell, extra_env, envp, extra_count, env_count);
        return make_start_result(env, -1, -1, error_number);
    }
    if (pid == 0) {
        if (prctl(PR_SET_PDEATHSIG, SIGHUP) != 0 || getppid() != expected_parent) _exit(125);
        if (chdir(cwd) != 0) _exit(126);
        for (long fd = 3; fd < max_fd; ++fd) close(static_cast<int>(fd));
        if (use_android_linker) execve(linker_path, linker_argv, envp);
        else execve(shell, shell_argv, envp);
        _exit(127);
    }

    const int flags = fcntl(master, F_GETFD);
    if (flags >= 0) fcntl(master, F_SETFD, flags | FD_CLOEXEC);
    free_start_buffers(cwd, home, tmp, shell, extra_env, envp, extra_count, env_count);
    jintArray result = make_start_result(env, master, static_cast<jint>(pid), 0);
    if (!result) {
        signal_group(pid, SIGHUP);
        wait_until(pid, 500);
        close(master);
    }
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_codespace_android_NativePty_read(JNIEnv* env, jobject, jint fd, jint max_bytes) {
    if (fd < 0) return nullptr;
    const int capacity = clamp_int(max_bytes, 1, static_cast<int>(kMaxReadBytes));
    unsigned char buffer[kMaxReadBytes];
    ssize_t count;
    do { count = ::read(fd, buffer, static_cast<size_t>(capacity)); } while (count < 0 && errno == EINTR);
    // EIO is how Linux/Bionic PTY masters report that the slave side closed.
    if (count <= 0) return nullptr;
    jbyteArray result = env->NewByteArray(static_cast<jsize>(count));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(count), reinterpret_cast<const jbyte*>(buffer));
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_codespace_android_NativePty_write(JNIEnv* env, jobject, jint fd, jbyteArray data) {
    if (fd < 0 || !data) return -EBADF;
    const jsize length = env->GetArrayLength(data);
    if (length < 0 || static_cast<size_t>(length) > kMaxWriteBytes) return -EINVAL;
    if (length == 0) return 0;
    jbyte* bytes = env->GetByteArrayElements(data, nullptr);
    if (!bytes) return -ENOMEM;
    size_t offset = 0;
    while (offset < static_cast<size_t>(length)) {
        const ssize_t written = ::write(fd, bytes + offset, static_cast<size_t>(length) - offset);
        if (written > 0) { offset += static_cast<size_t>(written); continue; }
        if (written < 0 && errno == EINTR) continue;
        const int error_number = errno ? errno : EIO;
        env->ReleaseByteArrayElements(data, bytes, JNI_ABORT);
        return -error_number;
    }
    env->ReleaseByteArrayElements(data, bytes, JNI_ABORT);
    return static_cast<jint>(offset);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_codespace_android_NativePty_resize(JNIEnv*, jobject, jint fd, jint cols, jint rows) {
    if (fd < 0) return -EBADF;
    struct winsize size{};
    size.ws_col = static_cast<unsigned short>(clamp_int(cols, 20, 300));
    size.ws_row = static_cast<unsigned short>(clamp_int(rows, 5, 120));
    if (ioctl(fd, TIOCSWINSZ, &size) != 0) return -errno;
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_codespace_android_NativePty_waitForExit(JNIEnv*, jobject, jint pid, jint timeout_ms) {
    return wait_until(static_cast<pid_t>(pid), clamp_int(timeout_ms, 0, 5000));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_codespace_android_NativePty_stop(JNIEnv*, jobject, jint fd, jint pid) {
    const pid_t child = static_cast<pid_t>(pid);
    if (child > 0) {
        signal_group(child, SIGHUP);
        int result = wait_until(child, 500);
        if (result == kStillRunning) { signal_group(child, SIGTERM); result = wait_until(child, 500); }
        if (result == kStillRunning) { signal_group(child, SIGKILL); result = wait_until(child, 1000); }
    }
    if (fd >= 0) close(fd);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_codespace_android_NativePty_signal(JNIEnv* env, jobject, jint fd, jint pid, jstring jname) {
    (void)fd; // Keep the PTY master open; only the child process group is signalled.
    char* name = copy_jstring(env, jname, 32, false);
    if (!name || pid <= 0) { free(name); return -EINVAL; }
    int number = 0;
    if (strcmp(name, "SIGINT") == 0 || strcmp(name, "CTRL+C") == 0) number = SIGINT;
    else if (strcmp(name, "SIGTERM") == 0) number = SIGTERM;
    else if (strcmp(name, "SIGKILL") == 0) number = SIGKILL;
    free(name);
    if (number == 0) return -EINVAL;
    if (kill(-static_cast<pid_t>(pid), number) != 0 && errno != ESRCH) {
        if (kill(static_cast<pid_t>(pid), number) != 0 && errno != ESRCH) return -errno;
    }
    return wait_until(static_cast<pid_t>(pid), number == SIGKILL ? 1000 : 500);
}

extern "C" JNIEXPORT void JNICALL
Java_com_codespace_android_NativePty_closeFd(JNIEnv*, jobject, jint fd) {
    if (fd >= 0) close(fd);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_codespace_android_NativePty_stopProcessGroup(JNIEnv*, jobject, jint group_pid) {
    const pid_t group = static_cast<pid_t>(group_pid);
    if (group <= 0 || getpgid(group) != group) return -EINVAL;
    if (kill(-group, SIGTERM) != 0 && errno != ESRCH) return -errno;
    usleep(300000);
    if (kill(-group, SIGKILL) != 0 && errno != ESRCH) return -errno;
    return 0;
}
