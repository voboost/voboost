#pragma once

#include <cassert>
#include <map>

// No VM or dynamic loader on the host. Capture the actual RegisterNatives calls,
// then invoke the recorded pointers with in-memory strings and local pipe ends.
namespace pipe_jni_test {
static std::string class_name, returned, thrown;
static std::map<std::string, void *> bindings;
static bool reject_events;
static jstring text(const char *s) {
    return reinterpret_cast<jstring>(const_cast<char *>(s));
}
static const char *chars(jstring s) {
    return reinterpret_cast<const char *>(s);
}
static jint capture(JNIEnv *, jclass, const JNINativeMethod *methods, jint count) {
    if (class_name == "ru/voboost/agents/AgentEvents") {
        if (reject_events) {
            return JNI_ERR;
        }
        assert(count == 7);
    } else if (class_name == "ru/voboost/agents/AgentLog") {
        assert(count == 1);
    } else {
        return JNI_OK;
    }
    for (jint i = 0; i < count; ++i) {
        const auto &m = methods[i];
        assert(m.fnPtr && m.name && m.signature);
        assert(bindings.emplace(class_name + "." + m.name + m.signature, m.fnPtr).second);
    }
    return JNI_OK;
}

template <typename T>
static T method(const char *descriptor, T expected) {
    void *address = bindings.at(std::string("ru/voboost/agents/") + descriptor);
    assert(address == reinterpret_cast<void *>(expected));
    return reinterpret_cast<T>(address);
}

static void exercise() {
    JNINativeInterface_ table{};
    table.GetObjectClass = [](JNIEnv *, jobject o) {
                               return reinterpret_cast<jclass>(o);
                           };
    table.GetMethodID = [](JNIEnv *, jclass c, const char *name, const char *sig) {
                            assert(std::strcmp(name, "loadClass") == 0);
                            assert(std::strcmp(sig, "(Ljava/lang/String;)Ljava/lang/Class;") == 0);
                            return reinterpret_cast<jmethodID>(c);
                        };
    table.NewStringUTF = [](JNIEnv *, const char *s) {
                             return text(s);
                         };
    table.CallObjectMethodV = [](JNIEnv *, jobject loader, jmethodID, va_list args) {
                                  class_name = chars(va_arg(args, jstring));
                                  return loader;
                              };
    table.GetStaticMethodID = [](JNIEnv *, jclass cls, const char *name, const char *signature) {
                                  return std::strcmp(name, "registerModule") == 0 &&
                                         std::strcmp(signature, "(Ljava/lang/String;Ljava/lang/String;"
                                                     "[Ljava/lang/String;Ljava/lang/ClassLoader;)V") == 0
               ? reinterpret_cast<jmethodID>(cls) : nullptr;
                              };
    table.RegisterNatives = capture;
    table.ExceptionCheck = [](JNIEnv *) -> jboolean {
                               return JNI_FALSE;
                           };
    table.DeleteLocalRef = [](JNIEnv *, jobject) {
                           };
    table.GetStringUTFChars = [](JNIEnv *, jstring s, jboolean *) {
                                  return chars(s);
                              };
    table.ReleaseStringUTFChars = [](JNIEnv *, jstring, const char *) {
                                  };
    table.GetStringLength = [](JNIEnv *, jstring s) {
                                return static_cast<jsize>(strlen(chars(s)));
                            };
    table.NewString = [](JNIEnv *, const jchar *s, jsize len) {
                          returned.assign(s, s + len);
                          return text(returned.c_str());
                      };
    table.FindClass = [](JNIEnv *, const char *name) {
                          return reinterpret_cast<jclass>(text(name));
                      };
    table.ThrowNew = [](JNIEnv *, jclass cls, const char *) -> jint {
                         thrown = reinterpret_cast<const char *>(cls);
                         return JNI_OK;
                     };
    JNIEnv env{&table};
    _jobject loader{};
    auto entry = reinterpret_cast<jclass>(&loader);
    assert(env.GetStaticMethodID(entry, AGENT_ENTRY_REGISTER_METHOD_NAME,
                                 AGENT_ENTRY_REGISTER_METHOD_SIG));
    assert(!env.GetStaticMethodID(entry, AGENT_ENTRY_REGISTER_METHOD_NAME, "()V"));
    reject_events = true;
    assert(!register_agent_pipe_natives(&env, &loader));
    bindings.clear();
    reject_events = false;
    assert(register_agent_pipe_natives(&env, &loader));
    assert(bindings.size() == 8);
    auto log = method("AgentLog.log(JILjava/lang/String;Ljava/lang/String;)V", native_log_impl);
    auto emit = method("AgentEvents.emit(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                       native_events_emit_impl);
    auto submit = method("AgentEvents.submitOwnedIntent"
                         "(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z",
                         native_events_submit_owned_intent_impl);
    auto ack = method("AgentEvents.takeMutationAck(J)Ljava/lang/String;",
                      native_events_take_mutation_ack_impl);
    auto saved = method("AgentEvents.takeSavedNative(J)Ljava/lang/String;",
                        native_events_take_saved_impl);
    auto take = method("AgentEvents.takeVehicleCommandNative(Ljava/lang/String;)Ljava/lang/String;",
                       native_take_vehicle_command);
    auto peek = method("AgentEvents.peekVehicleCommandNative(Ljava/lang/String;)Ljava/lang/String;",
                       native_peek_vehicle_command);
    auto epoch = method("AgentEvents.vehicleCommandTransportEpochNative()J",
                        native_vehicle_transport_epoch);
    assert(!bindings.contains("ru/voboost/agents/AgentEvents.takeMutationAck(I)Ljava/lang/String;"));
    emit(&env, nullptr, 1, nullptr, nullptr, nullptr);
    assert(thrown == "java/lang/IllegalArgumentException");
    thrown.clear();
    assert(!submit(&env, nullptr, 1, nullptr, nullptr, nullptr) && thrown.empty());
    int up[2], down[2];
    assert(pipe2(up, O_NONBLOCK) == 0 && pipe2(down, O_NONBLOCK) == 0);
    g_agent_log_fd = up[1];
    g_state_reply_fd = down[0];
    log(&env, nullptr, 42, 2, text("test"), text("hello"));
    char buffer[4096];
    ssize_t n = read(up[0], buffer, sizeof(buffer));
    assert(n > 0 && std::string(buffer, n).ends_with("L|42|test|2|hello\n"));
    g_downlink_snapshots.consume("A|31|{\"effective\":true}");
    g_downlink_snapshots.consume(R"(U|21|{"requestId":21,"userRevision":4,"disposition":"saved","field":{"kind":"enabled","agent":"launcher"},"value":false})");
    assert(!ack(&env, nullptr, 32) && !saved(&env, nullptr, 31));
    assert(ack(&env, nullptr, 31) && returned == "{\"effective\":true}");
    assert(saved(&env, nullptr, 21) && returned.find("launcher") != std::string::npos);
    assert(epoch(&env, nullptr) == 0);
    auto previous = g_downlink_transport_epoch.exchange(19);
    g_vehicle_transport_live.store(true);
    assert(epoch(&env, nullptr) == 19);
    g_downlink_snapshots.consume(R"(V|vehicle-drive-forced-ev|19|{"status":"native-transport-registered","receipt":{"ownerSession":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","bootId":"11111111-1111-4111-8111-111111111111","source":"vehicle-drive-forced-ev","pid":100,"endpointEpoch":7,"available":true}})");
    auto source = text("vehicle-drive-forced-ev");
    assert(!peek(&env, nullptr, source));
    assert(take(&env, nullptr, source) && returned.find("registered") != std::string::npos);
    assert(!take(&env, nullptr, source));
    g_downlink_snapshots.reset();
    g_downlink_transport_epoch.store(previous);
    auto request = g_state_request_id.load();
    std::string frames = "R|99999|ok|foreign\nR|" + std::to_string(request) + "|ok|fresh\n";
    assert(write(down[1], frames.data(), frames.size()) == static_cast<ssize_t>(frames.size()));
    auto answer = native_state_get_impl(&env, nullptr, text("test"), text("key"));
    assert(answer && std::strcmp(chars(answer), "fresh") == 0);
    assert(test_state_waits == std::vector<int>{500});
    test_state_waits.clear();
    test_state_elapsed_ms = 0;
    const char stale[] = "R|99999|ok|foreign\n";
    assert(write(down[1], stale, sizeof(stale) - 1) == ssize_t(sizeof(stale) - 1));
    assert(!native_state_get_impl(&env, nullptr, text("test"), text("key")));
    assert((test_state_waits == std::vector<int>{500, 375}));
    close(up[0]);
    close(down[1]);
    g_agent_log_fd = g_state_reply_fd = -1;
    close(up[1]);
    close(down[0]);
    g_event_uplink.reset();
    g_vehicle_transport_live.store(false);
}

static void cleanup() {
    int resident = open("/dev/null", O_RDONLY);
    assert(resident >= 0);
    g_bootstrap_fds.stage(resident, true);
    g_bootstrap_fds.publish();
    for (int result : {IMPLANT_INIT_FAILED, IMPLANT_INIT_DEFERRED}) {
        assert(!g_pipe_bootstrap_ready && g_pipe_bootstrap.manifest.empty());
        int staged = dup(resident);
        assert(staged >= 0);
        g_bootstrap_fds.stage(staged, true);
        g_pipe_bootstrap.manifest.push_back('x');
        g_pipe_bootstrap_ready = true;
        assert(fail_bootstrap_attempt(result) == result);
        assert(g_bootstrap_fds.staged_count() == 0 && fcntl(staged, F_GETFD) == -1);
        assert(!g_pipe_bootstrap_ready && g_pipe_bootstrap.manifest.empty());
        assert(g_bootstrap_fds.resident_count() == 1 && fcntl(resident, F_GETFD) >= 0);
    }
    g_bootstrap_fds.clear_resident();
}
} // namespace pipe_jni_test

extern "C" void vbi_test_pipe_jni() {
    pipe_jni_test::exercise();
    pipe_jni_test::cleanup();
}
