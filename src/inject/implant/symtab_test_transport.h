#pragma once

#include "bounded_elf_string.h"
#include "../injector/elf_parse.h"

#include <cassert>
#include <cerrno>
#include <cstddef>
#include <cstdio>
#include <cstdlib>
#include <fcntl.h>
#include <inttypes.h>
#include <unistd.h>
#include <vector>

struct Elf64_Shdr {
    uint32_t sh_name, sh_type;
    uint64_t sh_flags, sh_addr, sh_offset, sh_size;
    uint32_t sh_link, sh_info;
    uint64_t sh_addralign, sh_entsize;
};
static_assert(sizeof(Elf64_Shdr) == 64);
using Elf64_Addr = uint64_t;
#define ElfW(type) Elf64_ ## type
#define SHT_SYMTAB 2

static constexpr size_t kMaxProgramHeaders = 256;
static int maps_fd = -1;
static int fixture_open(const char *path, int flags) {
    if (std::strcmp(path, "/proc/self/maps") == 0) {
        assert(lseek(maps_fd, 0, SEEK_SET) == 0);
        return dup(maps_fd);
    }
    return open(path, flags);
}
static void vbi_symtab_trace(const char *, const char *, long) {
}
#define open fixture_open
#define VOBOOST_SYMTAB_HOST_TEST
