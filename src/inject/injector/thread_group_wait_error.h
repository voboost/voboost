#pragma once

int vbi_tg_classify_wait_error(int error_number) {
    return error_number == ESRCH ? VBI_TG_OP_GONE : VBI_TG_OP_ERROR;
}
