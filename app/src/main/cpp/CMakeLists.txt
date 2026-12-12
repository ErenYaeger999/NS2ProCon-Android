cmake_minimum_required(VERSION 3.22.1)
project(ns2pad C)
add_library(ns2pad SHARED pad.c)
target_compile_options(ns2pad PRIVATE -Wall -Wextra -Werror -Wno-unused-parameter)
