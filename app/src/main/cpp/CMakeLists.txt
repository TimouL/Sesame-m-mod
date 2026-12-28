cmake_minimum_required(VERSION 3.22.1)
project("sesame-native-hook")

find_package(shadowhook REQUIRED CONFIG)

add_library(jshield-native-hook SHARED jshield_native_hook.cpp)
target_link_libraries(jshield-native-hook shadowhook::shadowhook log)
