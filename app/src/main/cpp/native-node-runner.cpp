#include <node.h>

// Standalone Node entry point packaged beside libnode.so. Embedded Node sets
// process.execPath to this executable so child_process.fork() can start a new
// V8/Node instance rather than trying to re-execute Android's app_process.
int main(int argc, char* argv[]) {
    return node::Start(argc, argv);
}
