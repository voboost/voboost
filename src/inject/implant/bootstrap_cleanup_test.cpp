#include "bootstrap_fd_ownership.h"
#include "event_uplink.h"
#include "include/agent_entry_seam.h"
#include "log_transport.h"
#include "pipe_bootstrap.h"
#include "settings_loaded.h"

#include <cassert>
#include <fcntl.h>
#include <pthread.h>

// Drive the same failure exits with real owned descriptors. Pipes exercise
// ownership on Darwin, not Linux sealing or Java's lifetime of an artifact.
static BootstrapFdOwnership g_bootstrap_fds;
static PipeBootstrapEnvelope g_pipe_bootstrap;
static bool g_pipe_bootstrap_ready, g_pipe_bootstrap_channel_ready;
static std::atomic<bool> g_vehicle_transport_live, g_initialized, g_resident_ready;
static std::string g_resident_generation, g_resident_catalog_sha256;
static SettingsLoaded g_settings_loaded;
static pthread_mutex_t g_pipe_mutex = PTHREAD_MUTEX_INITIALIZER;
static LogTransport g_log_transport;
static EventUplink g_event_uplink;
static int g_agent_log_read_fd, g_agent_log_fd, g_state_reply_fd, g_state_reply_write_fd;
#define IMPLANT_LOGD(...) ((void)0)
#define IMPLANT_LOGE(...) ((void)0)
#include "bootstrap_cleanup.h"

static void check_failure(int result) {
    assert(!g_initialized && !g_pipe_bootstrap_ready && !g_pipe_bootstrap_channel_ready);
    assert(g_pipe_bootstrap.manifest.empty() && g_pipe_bootstrap.files.empty());
    int staged[2], logs[2], replies[2];
    assert(pipe(staged) == 0 && pipe(logs) == 0 && pipe(replies) == 0);
    g_bootstrap_fds.stage(staged[0], false);
    g_bootstrap_fds.stage(staged[1], true);
    g_agent_log_read_fd = logs[0];
    g_agent_log_fd = logs[1];
    g_state_reply_fd = replies[0];
    g_state_reply_write_fd = replies[1];
    g_pipe_bootstrap = {"manifest", {{"payload", {1, 2, 3}}}};
    g_pipe_bootstrap_ready = g_pipe_bootstrap_channel_ready = true;
    g_resident_generation = "generation";
    g_resident_catalog_sha256 = "catalog";
    g_vehicle_transport_live = g_initialized = g_resident_ready = true;

    assert(fail_bootstrap_attempt(result) == result);
    assert(!g_initialized && !g_resident_ready && !g_vehicle_transport_live);
    assert(g_resident_generation.empty() && g_resident_catalog_sha256.empty());
    assert(!g_pipe_bootstrap_ready && !g_pipe_bootstrap_channel_ready);
    assert(g_pipe_bootstrap.manifest.empty() && g_pipe_bootstrap.files.empty());
    assert(g_bootstrap_fds.staged_count() == 0 && g_bootstrap_fds.resident_count() == 0);
    assert(g_agent_log_read_fd == -1 && g_agent_log_fd == -1);
    assert(g_state_reply_fd == -1 && g_state_reply_write_fd == -1);
    for (int fd : {staged[0], staged[1], logs[0], logs[1], replies[0], replies[1]}) {
        assert(fcntl(fd, F_GETFD) == -1 && errno == EBADF);
    }
}

int main() {
    try {
        check_failure(IMPLANT_INIT_DEFERRED);
        check_failure(IMPLANT_INIT_FAILED);
    } catch (...) {
        return 1;
    }
}
