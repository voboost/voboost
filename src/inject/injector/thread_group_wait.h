#pragma once

static int system_attach(void *context, pid_t tid) {
    (void)context;
    long result;
    do {
        result = ptrace(PTRACE_ATTACH, tid, NULL, NULL);
    } while (result < 0 && errno == EINTR);
    if (result == 0) {
        return VBI_TG_OP_OK;
    }
    int attach_errno = result < 0 ? errno : EIO;
    if (attach_errno == ESRCH) {
        return VBI_TG_OP_GONE;
    }
    if (attach_errno != EPERM && attach_errno != EACCES) {
        TGDBG("attach tid=%d errno=%d (%s)", tid, attach_errno, strerror(attach_errno));
    } else {
        TGDBG("attach tid=%d denied errno=%d", tid, attach_errno);
    }
    return attach_errno == EPERM || attach_errno == EACCES ? VBI_TG_OP_DENIED : VBI_TG_OP_ERROR;
}

static int wait_stopped_bounded(pid_t tid) {
    for (int elapsed = 0; elapsed < VBI_TG_WAIT_TIMEOUT_MS;
         elapsed += VBI_TG_WAIT_STEP_MS) {
        int status = 0;
        pid_t result = waitpid(tid, &status, WNOHANG | __WALL);
        if (result == tid) {
            if (WIFEXITED(status) || WIFSIGNALED(status)) {
                return VBI_TG_OP_GONE;
            }
            return WIFSTOPPED(status) ? VBI_TG_OP_OK : VBI_TG_OP_ERROR;
        }
        if (result < 0 && errno != EINTR) {
            int wait_errno = errno;
            {
                char self_ctx[129] = {0};
                char tracee_ctx[129] = {0};
                int sfd = open("/proc/self/attr/current", O_RDONLY);
                if (sfd >= 0) {
                    ssize_t n = read(sfd, self_ctx, sizeof(self_ctx) - 1);
                    if (n > 0 && self_ctx[n - 1] == '\n') {
                        self_ctx[n - 1] = 0;
                    }
                    close(sfd);
                }
                int tfd;
                char tracee_path[64];
                snprintf(tracee_path, sizeof(tracee_path), "/proc/%d/attr/current", tid);
                tfd = open(tracee_path, O_RDONLY);
                if (tfd >= 0) {
                    ssize_t n = read(tfd, tracee_ctx, sizeof(tracee_ctx) - 1);
                    if (n > 0 && tracee_ctx[n - 1] == '\n') {
                        tracee_ctx[n - 1] = 0;
                    }
                    close(tfd);
                } else {
                    snprintf(tracee_ctx, sizeof(tracee_ctx), "open-failed");
                }
                TGDBG("wait tid=%d errno=%d (%s) self=%s tracee=%s",
                      tid, wait_errno, strerror(wait_errno), self_ctx, tracee_ctx);
            }
            return vbi_tg_classify_wait_error(wait_errno);
        }
        struct timespec delay = {0, (long)VBI_TG_WAIT_STEP_MS * 1000 * 1000};
        nanosleep(&delay, NULL);
    }
    TGDBG("wait tid=%d timeout after %d ms", tid, (int)VBI_TG_WAIT_TIMEOUT_MS);
    return VBI_TG_OP_ERROR;
}
