cmake_minimum_required(VERSION 3.22.1)
project(glowcore CXX)

add_library(glowcore SHARED glowcore.cpp)

set_target_properties(glowcore PROPERTIES
        CXX_STANDARD 17
        CXX_STANDARD_REQUIRED ON
        CXX_EXTENSIONS OFF)

# 车机为 32 位 x86，体积优先：-Os + 去掉异常/RTTI 之外的重型特性
target_compile_options(glowcore PRIVATE -Os -ffunction-sections -fdata-sections -fvisibility=hidden -fno-exceptions -fno-rtti)
target_link_options(glowcore PRIVATE -Wl,--gc-sections -Wl,--strip-all)

find_library(log-lib log)
target_link_libraries(glowcore ${log-lib})
