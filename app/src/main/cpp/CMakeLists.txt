cmake_minimum_required(VERSION 3.22.1)
project(attoxp C CXX)

get_filename_component(REPO "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)
set(VENDOR "${REPO}/vendor/attoxp")
if(NOT DEFINED AXP_APP)
  set(AXP_APP "counter")
endif()
if(NOT DEFINED AXP_GUEST_LL)
  set(AXP_GUEST_LL "${VENDOR}/atto-xp-examples/guest/${AXP_APP}.ll")
endif()
if(NOT DEFINED AXP_SMOKE_C)
  set(AXP_SMOKE_C "${VENDOR}/atto-xp-examples/apps/${AXP_APP}/smoke.c")
endif()

set(SOURCES
  attoxp_jni.c
  "${VENDOR}/atto-xp-abi/native/attoxp_wire.c"
  "${VENDOR}/atto-xp-runtime/native/attoxp_app.c"
  "${VENDOR}/atto-xp-runtime/native/attoxp_handle_table.c"
  "${VENDOR}/atto-xp-runtime/native/attoxp_smoke.c"
  "${AXP_SMOKE_C}")

# An app that is an Atto process: a folder with a libatto-app.a for each ABI.
if(DEFINED AXP_ATTO_APP)
  add_library(attoxp SHARED ${SOURCES}
    attoxp_jni_process.c
    "${VENDOR}/atto-xp-runtime/native/attoxp_process.c"
    "${VENDOR}/atto-xp-runtime/native/attoxp_screen_smoke.c"
    "${VENDOR}/atto-xp-runtime/native/attoxp_atto_app.c")
  target_compile_definitions(attoxp PRIVATE AXP_APP_PROCESS)
  target_include_directories(attoxp PRIVATE "${AXP_ATTO_INCLUDE}")
  target_link_libraries(attoxp PRIVATE "${AXP_ATTO_APP}/${ANDROID_ABI}/libatto-app.a" android)
  set_target_properties(attoxp PROPERTIES LINKER_LANGUAGE CXX)
else()
# The guest is target-neutral IR, so compile it with this ABI's own compiler.
set(GUEST_OBJECT "${CMAKE_CURRENT_BINARY_DIR}/guest.o")
add_custom_command(
  OUTPUT "${GUEST_OBJECT}"
  COMMAND "${CMAKE_C_COMPILER}" "--target=${CMAKE_C_COMPILER_TARGET}" -O2 -fPIC
          -Wno-override-module -x ir "${AXP_GUEST_LL}" -c -o "${GUEST_OBJECT}"
  DEPENDS "${AXP_GUEST_LL}"
  VERBATIM)

add_library(attoxp SHARED ${SOURCES}
  "${VENDOR}/atto-xp-abi/native/attoxp_guest_glue.c"
  "${GUEST_OBJECT}")
endif()
target_include_directories(attoxp PRIVATE
  "${VENDOR}/atto-xp-abi/include" "${VENDOR}/atto-xp-runtime/include")
set_property(TARGET attoxp PROPERTY C_STANDARD 11)
target_compile_options(attoxp PRIVATE -Wall -Wextra -Werror)
target_link_libraries(attoxp PRIVATE log)
