cmake_minimum_required(VERSION 3.22.1)
project(debt_core)

add_library(debt_core SHARED debt_math.cpp)
target_link_options(debt_core PRIVATE "-Wl,-z,max-page-size=16384")

find_library(android_log log)
target_link_libraries(debt_core ${android_log})
