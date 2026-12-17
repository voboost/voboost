// Test-only unity builds use private functions, not just the public headers.
// Keep the intentional implementation includes here: a command-line -include
// of a source file triggers a locationless clang-tidy error. The check remains
// enabled for every other include and for the production units themselves.
#if defined(VOBOOST_PSTATE_HOST_TEST)
#undef VOBOOST_PSTATE_HOST_TEST
#include "../injector/pstate_test_transport.h"
#include "../injector/injector.c"  // NOLINT(bugprone-suspicious-include)
#elif defined(VOBOOST_SYMTAB_HOST_TEST)
#undef VOBOOST_SYMTAB_HOST_TEST
#include "../implant/symtab_test_transport.h"
#include "../implant/safe_resolve.cpp"  // NOLINT(bugprone-suspicious-include)
#elif defined(VOBOOST_PUBLICATION_HOST_TEST)
// NOLINTNEXTLINE(bugprone-suspicious-include)
#include "../build/third-party-source/lsplant/lsplant/src/main/jni/lsplant.cc"
#else
#error Missing host fixture selection
#endif
