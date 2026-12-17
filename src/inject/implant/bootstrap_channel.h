#pragma once

// The caller owns the envelope and descriptors. Failures must use its cleanup path.
static int load_bootstrap_channel() {
    if (g_pipe_bootstrap.manifest.empty()) {
        int flags = fcntl(g_state_reply_fd, F_GETFL, 0);
        if (flags < 0 || fcntl(g_state_reply_fd, F_SETFL, flags & ~O_NONBLOCK) != 0) {
            return fail_bootstrap_attempt(IMPLANT_INIT_FAILED);
        }
        PipeBootstrapReadDiag diag = {nullptr, 0};
        if (!read_pipe_bootstrap_diag(g_state_reply_fd, &g_pipe_bootstrap, &diag)) {
            IMPLANT_LOGE("pipe bootstrap read failed: stage=%s errno=%d fd=%d",
                         diag.stage ? diag.stage : "unknown", diag.error,
                         g_state_reply_fd);
            return fail_bootstrap_attempt(IMPLANT_INIT_FAILED);
        }
        if (fcntl(g_state_reply_fd, F_SETFL, flags | O_NONBLOCK) != 0) {
            return fail_bootstrap_attempt(IMPLANT_INIT_FAILED);
        }
        g_pipe_bootstrap_ready = true;
    }

    return stage_bootstrap_worker();
}
