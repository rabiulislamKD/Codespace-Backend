cmake_minimum_required(VERSION 3.22.1)
project(codespace_node_runtime LANGUAGES CXX)

if(NOT DEFINED CODESPACE_NODE_ROOT)
    message(FATAL_ERROR "CODESPACE_NODE_ROOT is required; run prepareNodeMobileRuntime first")
endif()

add_library(node SHARED IMPORTED)
set_target_properties(node PROPERTIES
    IMPORTED_LOCATION "${CODESPACE_NODE_ROOT}/jni/${ANDROID_ABI}/libnode.so"
)

add_library(codespace_node SHARED native-node.cpp)
target_include_directories(codespace_node PRIVATE "${CODESPACE_NODE_ROOT}/include/node")
find_library(log-lib log)
find_library(android-lib android)
target_link_libraries(codespace_node PRIVATE node ${log-lib} ${android-lib})
target_compile_features(codespace_node PRIVATE cxx_std_20)

# Interactive Android terminal PTY bridge. bionic exposes forkpty/openpty from
# API 23; CodeSpace's minSdk 26 therefore has these public NDK APIs.
add_library(codespace_pty SHARED native-pty.cpp)
target_compile_features(codespace_pty PRIVATE cxx_std_20)

# Standalone Node entry point for child_process.fork(). The executable is
# deliberately packaged as a .so-named ELF in jniLibs so Android extracts it
# to nativeLibraryDir with executable permissions beside libnode.so.
add_executable(codespace_node_runner native-node-runner.cpp)
target_include_directories(codespace_node_runner PRIVATE "${CODESPACE_NODE_ROOT}/include/node")
target_link_libraries(codespace_node_runner PRIVATE node ${log-lib} ${android-lib})
target_compile_features(codespace_node_runner PRIVATE cxx_std_20)
set_target_properties(codespace_node_runner PROPERTIES
    OUTPUT_NAME "codespace-node-runner"
    PREFIX "lib"
    SUFFIX ".so"
    RUNTIME_OUTPUT_DIRECTORY "${CODESPACE_NODE_ROOT}/jni/${ANDROID_ABI}"
    BUILD_RPATH "$ORIGIN"
    INSTALL_RPATH "$ORIGIN"
)
