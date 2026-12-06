package com.codespace.android

fun main() {
    val builder = ProcessBuilder("/bin/sh", "-c", "env")
    val inherited = builder.environment()
    inherited["JAVA_TOOL_OPTIONS"] = "-javaagent:/tmp/injected.jar"
    inherited["NODE_OPTIONS"] = "--require=/tmp/injected.js"
    inherited["NODE_PATH"] = "/tmp/modules"
    inherited["HTTP_PROXY"] = "http://proxy.invalid:8080"
    inherited["API_ACCESS_TOKEN"] = "must-not-leak"
    inherited["LD_PRELOAD"] = "/tmp/injected.so"
    inherited["ANDROID_ROOT"] = "/system"
    inherited["ANDROID_DATA"] = "/data"
    inherited["ANDROID_RUNTIME_ROOT"] = "/apex/com.android.runtime"
    inherited["LD_LIBRARY_PATH"] = "/system/lib64:/system_ext/lib64:/apex/com.android.runtime/lib64:/tmp/untrusted:/data/app/com.other.app/lib/arm64:/data/app/~~hash/com.codespace.android-123/lib/arm64"

    AndroidChildProcessEnvironment.configure(builder, linkedMapOf(
        "HOME" to "/data/user/0/com.codespace.android/files/workspace",
        "TMPDIR" to "/data/user/0/com.codespace.android/cache",
        "PWD" to "/data/user/0/com.codespace.android/files/workspace/project",
        "PATH" to "/usr/bin",
        "LANG" to "C.UTF-8",
        "NODE_OPTIONS" to "--max-old-space-size=384"
    ))
    val env = builder.environment()
    check(env["HOME"]?.endsWith("/workspace") == true)
    check(env["PATH"]?.contains("/usr/bin") == true)
    check(env["LANG"] == "C.UTF-8")
    check(env["NODE_OPTIONS"] == "--max-old-space-size=384")
    check(env["ANDROID_ROOT"] == "/system")
    check(env["ANDROID_DATA"] == "/data")
    check(env["ANDROID_RUNTIME_ROOT"] == "/apex/com.android.runtime")
    check(env["LD_LIBRARY_PATH"] == "/system/lib64:/system_ext/lib64:/apex/com.android.runtime/lib64:/data/app/~~hash/com.codespace.android-123/lib/arm64")
    check(listOf("JAVA_TOOL_OPTIONS", "NODE_PATH", "HTTP_PROXY", "API_ACCESS_TOKEN", "LD_PRELOAD").none(env::containsKey))
    val child = builder.start()
    val childOutput = child.inputStream.bufferedReader().use { it.readText() }
    check(child.waitFor() == 0)
    check("NODE_OPTIONS=--max-old-space-size=384" in childOutput)
    check("JAVA_TOOL_OPTIONS=" !in childOutput && "HTTP_PROXY=" !in childOutput && "API_ACCESS_TOKEN=" !in childOutput)

    val invalidPathBuilder = ProcessBuilder("/bin/sh")
    invalidPathBuilder.environment()["LD_LIBRARY_PATH"] = "/tmp/only-untrusted"
    AndroidChildProcessEnvironment.configure(invalidPathBuilder, mapOf("LANG" to "C"))
    check(!invalidPathBuilder.environment().containsKey("LD_LIBRARY_PATH"))

    val invalidKeyBuilder = ProcessBuilder("/bin/sh")
    invalidKeyBuilder.environment()["KEEP_IF_REJECTED"] = "yes"
    check(runCatching { AndroidChildProcessEnvironment.configure(invalidKeyBuilder, mapOf("LD_PRELOAD" to "/tmp/x.so")) }.isFailure)
    check(invalidKeyBuilder.environment()["KEEP_IF_REJECTED"] == "yes") // validation is before mutation

    check(runCatching { AndroidChildProcessEnvironment.configure(ProcessBuilder("/bin/sh"), mapOf("BAD=KEY" to "x")) }.isFailure)
    check(runCatching { AndroidChildProcessEnvironment.configure(ProcessBuilder("/bin/sh"), mapOf("GOOD" to "bad\nvalue")) }.isFailure)
    check(runCatching { AndroidChildProcessEnvironment.configure(ProcessBuilder("/bin/sh"), mapOf("GOOD" to "x".repeat(8193))) }.isFailure)
    check(runCatching { AndroidChildProcessEnvironment.configure(ProcessBuilder("/bin/sh"), mapOf("GOOD" to "é".repeat(4097))) }.isFailure)

    println("Android child process environment: 19/19 passed")
}
