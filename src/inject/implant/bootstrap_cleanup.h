#pragma once

// Like bootstrap_channel.h, this uses the owning translation unit's attempt state.
static void close_bootstrap_storage() {
    g_bootstrap_fds.discard_staged();
    g_pipe_bootstrap = PipeBootstrapEnvelope{};
    g_pipe_bootstrap_ready = false;
}

static void reset_pre_resident_bootstrap() {
    g_vehicle_transport_live.store(false, std::memory_order_release);
    close_bootstrap_storage();
    g_pipe_bootstrap_channel_ready = false;
    g_resident_generation.clear();
    g_resident_catalog_sha256.clear();
    g_settings_loaded.reset();
    pthread_mutex_lock(&g_pipe_mutex);
    g_log_transport.abandon_pending();
    g_event_uplink.reset();
    pthread_mutex_unlock(&g_pipe_mutex);
    for (int *fd : {&g_agent_log_read_fd, &g_agent_log_fd,
                    &g_state_reply_fd, &g_state_reply_write_fd}) {
        if (*fd >= 0) {
            close(*fd);
            *fd = -1;
        }
    }
    g_initialized.store(false, std::memory_order_release);
    g_resident_ready.store(false, std::memory_order_release);
}

static int fail_bootstrap_attempt(int result) {
    /* Phase two is transactional.  Once loading fails, no endpoint, staged
     * memfd, envelope byte, generation identity, or initialization guard from
     * this attempt may survive.  The daemon can start a complete fresh phase
     * one on the same live process. */
    if (result == IMPLANT_INIT_DEFERRED) {
        IMPLANT_LOGD("bootstrap deferred result=%d", result);
    } else {
        IMPLANT_LOGE("fail_bootstrap_attempt result=%d", result);
    }
    reset_pre_resident_bootstrap();
    return result;
}
