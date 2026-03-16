cmake_minimum_required(VERSION 3.22.1)

project("quonx-llama")

# Add llama.cpp as a subdirectory if it were present, 
# but for now we'll define the bridge.

add_library(llama-android SHARED
    llama-bridge.cpp
)

add_library(quonx-treesitter SHARED
    treesitter-bridge.cpp
)

find_library(log-lib log)

target_link_libraries(llama-android
    ${log-lib}
)

target_link_libraries(quonx-treesitter
    ${log-lib}
)
