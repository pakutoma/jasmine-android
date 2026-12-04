cmake_minimum_required(VERSION 3.22.1)
project(kkc_madvise C)

add_library(kkc_madvise SHARED kkc_madvise.c)
target_compile_options(kkc_madvise PRIVATE -O2 -Wall -Wextra)
target_link_options(kkc_madvise PRIVATE "-Wl,-z,max-page-size=16384")
