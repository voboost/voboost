#pragma once

#define _GNU_SOURCE
#include <assert.h>
#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <sys/ptrace.h>
#include <unistd.h>
#include <time.h>

#ifndef PTRACE_GETREGSET
#define PTRACE_GETREGSET 0x4204
#define PTRACE_SETREGSET 0x4205
#define PTRACE_GETSIGINFO 0x4202
#define PTRACE_CONT 7
#define PTRACE_EVENT_CLONE 3
#endif
#ifndef __WALL
#define __WALL 0x40000000
#endif

static FILE *mock_fopen(const char *path, const char *mode);
static int mock_open(const char *path, int flags, ...);
static ssize_t mock_read(int fd, void *bytes, size_t length);
static int mock_close(int fd);
static ssize_t mock_readlink(const char *path, char *bytes, size_t length);
static int mock_nanosleep(const struct timespec *request, struct timespec *remaining);
static long mock_ptrace(int request, pid_t pid, void *address, void *data);

/* Compile the actual entry point and static per-call gate, replacing only
 * external kernel/proc transport. No admission/detach/retry code is copied. */
#define fopen mock_fopen
#define open mock_open
#define read mock_read
#define close mock_close
#define readlink mock_readlink
#define nanosleep mock_nanosleep
#define ptrace mock_ptrace
