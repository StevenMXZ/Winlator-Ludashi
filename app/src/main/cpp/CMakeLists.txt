cmake_minimum_required(VERSION 3.22.1)

project(Winlator)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O2 -Wno-unused-function -Wimplicit-function-declaration")

add_subdirectory(OpenXR-SDK)
add_subdirectory(patchelf)
add_subdirectory(adrenotools)

include(FetchContent)
if(DEFINED ENV{VULKAN_HEADERS} AND EXISTS "$ENV{VULKAN_HEADERS}/vulkan/vulkan.h")
    set(ZEROFG_VULKAN_HEADERS_DIR "$ENV{VULKAN_HEADERS}" CACHE PATH "" FORCE)
elseif(CMAKE_SYSROOT AND EXISTS "${CMAKE_SYSROOT}/usr/include/vulkan/vulkan.h")
    set(ZEROFG_VULKAN_HEADERS_DIR "${CMAKE_SYSROOT}/usr/include" CACHE PATH "" FORCE)
endif()
set(ZEROFG_PREBUILT_SHADERS "ON" CACHE STRING "" FORCE)
FetchContent_Declare(
    zerofg
    URL https://github.com/ZeroFGLabs/ZeroFG/archive/1e4b887c535d68d94051a9603026d04f60994e0b.tar.gz
    URL_HASH SHA256=a7431054a0e3d9333b984c805c7008fcfe2d5bf156404b5cd5d542498f990f2a
)
FetchContent_MakeAvailable(zerofg)
set_target_properties(zerofg PROPERTIES POSITION_INDEPENDENT_CODE ON)

add_library(zerofg_host STATIC
    winlator/renderer/zerofg/zerofg_engine.cpp
    winlator/renderer/zerofg/zerofg_present_thread.cpp
    winlator/renderer/zerofg/zerofg_displayx_pacer.cpp
    winlator/renderer/zerofg/displayx_zerofg.cpp
)
set_target_properties(zerofg_host PROPERTIES
    POSITION_INDEPENDENT_CODE ON
    CXX_STANDARD 20
    CXX_STANDARD_REQUIRED ON
)
target_compile_options(zerofg_host PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden)
target_include_directories(zerofg_host PUBLIC
    ${CMAKE_CURRENT_SOURCE_DIR}/winlator/renderer
)
target_include_directories(zerofg_host PRIVATE
    ${CMAKE_CURRENT_BINARY_DIR}
)
target_link_libraries(zerofg_host PUBLIC
    zerofg::zerofg
    adrenotools
    log
    android
    dl
)

add_library(gpuusage SHARED gpuusage/kgsl_busy.c)

# Shaders for Winlator Labs' offscreen rotating 3D cube benchmark.
# Generated only at build time; no impact on normal VulkanRendererContext.
add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_vert.h
    COMMAND glslangValidator -V --vn labs_cube_vert_code -x
            -o ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_vert.h
            ${CMAKE_CURRENT_SOURCE_DIR}/winlator/labs_cube.vert
    DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/winlator/labs_cube.vert
)
add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_frag.h
    COMMAND glslangValidator -V --vn labs_cube_frag_code -x
            -o ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_frag.h
            ${CMAKE_CURRENT_SOURCE_DIR}/winlator/labs_cube.frag
    DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/winlator/labs_cube.frag
)
add_custom_target(labs_cube_shaders DEPENDS
    ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_vert.h
    ${CMAKE_CURRENT_BINARY_DIR}/labs_cube_frag.h
)

set(EFFECTCOMPOSER_SHADERS color_swap copy_rgba crt hdr vivid anime filmic gameclarity tonemap postfx upscale_sgsr upscale_fsr upscale_fsr_rcas upscale_lanczos upscale_lsr)
set(EFFECTCOMPOSER_SHADER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/winlator/renderer/effectcomposer/shaders)
set(EFFECTCOMPOSER_SHADER_HEADERS)
foreach(SHADER ${EFFECTCOMPOSER_SHADERS})
    add_custom_command(
        OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/${SHADER}_spv.h
        COMMAND glslangValidator -V --vn ${SHADER}_spv -x
                -o ${CMAKE_CURRENT_BINARY_DIR}/${SHADER}_spv.h
                ${EFFECTCOMPOSER_SHADER_DIR}/${SHADER}.comp
        DEPENDS ${EFFECTCOMPOSER_SHADER_DIR}/${SHADER}.comp
        COMMENT "Compiling ${SHADER}.comp -> ${SHADER}_spv.h"
    )
    list(APPEND EFFECTCOMPOSER_SHADER_HEADERS ${CMAKE_CURRENT_BINARY_DIR}/${SHADER}_spv.h)
endforeach()
add_custom_target(effectcomposer_shaders DEPENDS ${EFFECTCOMPOSER_SHADER_HEADERS})
add_dependencies(zerofg_host effectcomposer_shaders)

# Add Winlator shared library
add_library(winlator SHARED
        xr/engine.c
        xr/framebuffer.c
        xr/input.c
        xr/main.c
        xr/math.c
        xr/renderer.c
        winlator/drawable.c
        winlator/gpu_image.c
        winlator/process_helper.c
        winlator/sysvshared_memory.c
        winlator/xinput_stream.c
        winlator/xoutput_stream.c
        winlator/xconnector_epoll.c
        winlator/vulkan.c
        winlator/renderer/egl.cpp
        winlator/renderer/renderer_jni.cpp
        winlator/renderer/shader.cpp
        winlator/renderer/window.cpp
        winlator/renderer/cursor.cpp
        winlator/renderer/xform.cpp
        winlator/renderer/view_transformation.cpp
        winlator/renderer/displayx.cpp
        winlator/renderer/effectcomposer/effect_composer.cpp
        winlator/renderer/effectcomposer/effect_composer_pool.cpp
        winlator/renderer/effectcomposer/effects/color_swap_effect.cpp
        winlator/renderer/effectcomposer/effects/copy_rgba_effect.cpp
        winlator/renderer/effectcomposer/effects/crt_effect.cpp
        winlator/renderer/effectcomposer/effects/hdr_effect.cpp
        winlator/renderer/effectcomposer/effects/vivid_effect.cpp
        winlator/renderer/effectcomposer/effects/anime_effect.cpp
        winlator/renderer/effectcomposer/effects/filmic_effect.cpp
        winlator/renderer/effectcomposer/effects/gameclarity_effect.cpp
        winlator/renderer/effectcomposer/effects/tonemap_effect.cpp
        winlator/renderer/effectcomposer/effects/postfx_effect.cpp
        winlator/renderer/effectcomposer/effects/upscale_effect.cpp
)

add_dependencies(winlator labs_cube_shaders effectcomposer_shaders)
target_include_directories(winlator PRIVATE ${CMAKE_CURRENT_BINARY_DIR})
target_compile_options(winlator PRIVATE -Wall -Wextra)
target_compile_features(winlator PRIVATE cxx_std_20)
target_include_directories(winlator PRIVATE winlator/renderer winlator/renderer/effectcomposer winlator/renderer/effectcomposer/effects winlator/include)

target_link_libraries(winlator
        log
        m
        android
        jnigraphics
        openxr_loader
        EGL
        GLESv2
        GLESv3
        adrenotools
        vulkan
        zerofg_host
)

# Add Fake Input library for controller emulation (loaded via LD_PRELOAD)
add_library(fakeinput SHARED
        winlator/fakeinput.cpp
)

target_compile_options(fakeinput PRIVATE -Wall -Wextra -fvisibility=hidden)

target_link_libraries(fakeinput
        log
        dl
)

# Keep the Pypetto DisplayX/EGL target above untouched.  The optional Vulkan
# renderer is a separate JNI library so selecting it cannot change the native
# presentation path used by DisplayX or EGL.
set(VULKAN_RENDERER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/winlator/renderer/vulkan)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_vert.h
    COMMAND glslangValidator -V --vn window_vert_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_vert.h
            ${VULKAN_RENDERER_DIR}/window.vert
    DEPENDS ${VULKAN_RENDERER_DIR}/window.vert
    COMMENT "Compiling window.vert -> window_vert.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_frag.h
    COMMAND glslangValidator -V --vn window_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_frag.h
            ${VULKAN_RENDERER_DIR}/window.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window.frag
    COMMENT "Compiling window.frag -> window_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_sgsr_frag.h
    COMMAND glslangValidator -V --vn window_sgsr_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_sgsr_frag.h
            ${VULKAN_RENDERER_DIR}/window_sgsr.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_sgsr.frag
    COMMENT "Compiling window_sgsr.frag -> window_sgsr_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_fsr1_frag.h
    COMMAND glslangValidator -V --vn window_fsr1_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_fsr1_frag.h
            ${VULKAN_RENDERER_DIR}/window_fsr1.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_fsr1.frag
    COMMENT "Compiling single-pass FSR -> window_fsr1_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_lanczos_frag.h
    COMMAND glslangValidator -V --vn window_lanczos_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_lanczos_frag.h
            ${VULKAN_RENDERER_DIR}/window_lanczos.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_lanczos.frag
    COMMENT "Compiling Lanczos 2 -> window_lanczos_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_stretch_frag.h
    COMMAND glslangValidator -V --vn window_stretch_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_stretch_frag.h
            ${VULKAN_RENDERER_DIR}/window_stretch.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_stretch.frag
    COMMENT "Compiling window_stretch.frag -> window_stretch_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_postfx_frag.h
    COMMAND glslangValidator -V --vn window_postfx_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_postfx_frag.h
            ${VULKAN_RENDERER_DIR}/window_postfx.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_postfx.frag
    COMMENT "Compiling window_postfx.frag -> window_postfx_frag.h"
)

foreach(LSR_SHADER window_lsr)
    add_custom_command(
        OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/${LSR_SHADER}_frag.h
        COMMAND glslangValidator -V --vn ${LSR_SHADER}_frag_code -x
                -o ${CMAKE_CURRENT_BINARY_DIR}/${LSR_SHADER}_frag.h
                ${VULKAN_RENDERER_DIR}/${LSR_SHADER}.frag
        DEPENDS ${VULKAN_RENDERER_DIR}/${LSR_SHADER}.frag)
endforeach()

set(VULKAN_CONTEXT_SOURCE ${VULKAN_RENDERER_DIR}/VulkanRendererContext.cpp)
set(VULKAN_CONTEXT_LEGACY ${CMAKE_CURRENT_BINARY_DIR}/VulkanRendererContext_legacy.cpp)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${VULKAN_CONTEXT_SOURCE})
file(READ ${VULKAN_CONTEXT_SOURCE} VULKAN_CONTEXT_TEXT)

set(PIPELINE_OPT_INCLUDE_MARKER "#include <dlfcn.h>\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${PIPELINE_OPT_INCLUDE_MARKER}" PIPELINE_OPT_INCLUDE_POS)
if(PIPELINE_OPT_INCLUDE_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: pipeline-opt include marker not found")
endif()
string(REPLACE
    "${PIPELINE_OPT_INCLUDE_MARKER}"
    "#include <dlfcn.h>\n#include \"VulkanRendererPipelineOpt.h\"\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(PIPELINE_OPT_DESTROY_MARKER "    vk_.DeviceWaitIdle(device);\n    for (auto& [id, wt] : texMap) destroyWinTex(wt);")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${PIPELINE_OPT_DESTROY_MARKER}" PIPELINE_OPT_DESTROY_POS)
if(PIPELINE_OPT_DESTROY_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: pipeline-opt destroy marker not found")
endif()
string(REPLACE
    "${PIPELINE_OPT_DESTROY_MARKER}"
    "    vk_.DeviceWaitIdle(device);\n    VulkanRendererDestroyOpaquePipeline(this);\n    for (auto& [id, wt] : texMap) destroyWinTex(wt);"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(LANCZOS_DESTROY_MARKER "    if (fsr1Pipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, fsr1Pipeline, nullptr);\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${LANCZOS_DESTROY_MARKER}" LANCZOS_DESTROY_POS)
if(LANCZOS_DESTROY_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: Lanczos destroy marker not found")
endif()
string(REPLACE
    "${LANCZOS_DESTROY_MARKER}"
    "    if (fsr1Pipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, fsr1Pipeline, nullptr);\n    if (lanczosPipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, lanczosPipeline, nullptr);\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(RECORD_CMD_MARKER "void VulkanRendererContext::recordCmdBuf(VkCommandBuffer cb, uint32_t imgIdx,")
set(RENDER_LOOP_MARKER "\nvoid VulkanRendererContext::renderLoop() {")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${RECORD_CMD_MARKER}" RECORD_CMD_POS)
string(FIND "${VULKAN_CONTEXT_TEXT}" "${RENDER_LOOP_MARKER}" RENDER_LOOP_POS)
if(RECORD_CMD_POS EQUAL -1 OR RENDER_LOOP_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: unable to isolate legacy recordCmdBuf")
endif()
string(REPLACE
    "${RECORD_CMD_MARKER}"
    "#if 0\n${RECORD_CMD_MARKER}"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")
string(REPLACE
    "${RENDER_LOOP_MARKER}"
    "\n#endif\n${RENDER_LOOP_MARKER}"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(FILTER_CREATE_MARKER "    if (mode == 3 && fsr1Pipeline == VK_NULL_HANDLE) createFsr1Pipeline();\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${FILTER_CREATE_MARKER}" FILTER_CREATE_POS)
if(FILTER_CREATE_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: filter creation marker not found")
endif()
string(REPLACE
    "${FILTER_CREATE_MARKER}"
    "    if (mode == 3 && fsr1Pipeline == VK_NULL_HANDLE) createFsr1Pipeline();\n    if (mode == 4 && lanczosPipeline == VK_NULL_HANDLE) createLanczosPipeline();\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

string(REPLACE
    "auto modeName=[](int m){ return m==1?\"NEAREST\":m==2?\"SGSR\":m==3?\"FSR1\":\"LINEAR\"; };"
    "auto modeName=[](int m){ return m==1?\"NEAREST\":m==2?\"SGSR\":m==3?\"FSR\":m==4?\"LANCZOS2\":m==5?\"COLOR_BOOST\":m==6?\"LSR\":\"LINEAR\"; };"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")
string(REPLACE
    "filterMode, filterMode==3?\"FSR1\":filterMode==2?\"SGSR\":filterMode==1?\"NEAREST\":\"LINEAR\");"
    "filterMode, filterMode==6?\"LSR\":filterMode==5?\"COLOR_BOOST\":filterMode==4?\"LANCZOS2\":filterMode==3?\"FSR\":filterMode==2?\"SGSR\":filterMode==1?\"NEAREST\":\"LINEAR\");"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

file(WRITE ${VULKAN_CONTEXT_LEGACY} "${VULKAN_CONTEXT_TEXT}")

include_directories(
        ${CMAKE_CURRENT_BINARY_DIR}
        ${VULKAN_RENDERER_DIR}
)

add_subdirectory(wfg)
add_subdirectory(lsfg-import)

add_library(vulkan_renderer SHARED
        winlator/renderer/vulkan/vulkan_jni.cpp
        ${VULKAN_CONTEXT_LEGACY}
        winlator/renderer/vulkan/VulkanRendererLsr.cpp
        ${CMAKE_CURRENT_BINARY_DIR}/window_lsr_frag.h
        winlator/renderer/vulkan/VulkanRendererFilters.cpp
        winlator/renderer/vulkan/VulkanRendererWfg.cpp
        winlator/renderer/vulkan/zerofg/vkr_zerofg.cpp
        winlator/renderer/vulkan/VulkanRendererPipelineOpt.cpp
        winlator/renderer/vulkan/vk_dispatch.c

        winlator/renderer/vulkan/lsfg/lsfg_dll.c
        winlator/renderer/vulkan/lsfg/lsfg_common.cpp
        winlator/renderer/vulkan/lsfg/lsfg_shaders.cpp
        winlator/renderer/vulkan/lsfg/lsfg_mipmaps.cpp
        winlator/renderer/vulkan/lsfg/lsfg_generate.cpp
        winlator/renderer/vulkan/lsfg/lsfg_alpha.cpp
        winlator/renderer/vulkan/lsfg/lsfg_beta.cpp
        winlator/renderer/vulkan/lsfg/lsfg_gamma.cpp
        winlator/renderer/vulkan/lsfg/lsfg_delta.cpp
        winlator/renderer/vulkan/lsfg/lsfg_chain.cpp
        winlator/renderer/vulkan/lsfg/lsfg_pacer.cpp
        winlator/renderer/vulkan/lsfg/vkr_lsfg.cpp
        winlator/renderer/vulkan/lsfg/lsfg_jni.c

        winlator/renderer/vulkan/view_transformation.cpp
        winlator/renderer/vulkan/xform.cpp

        ${CMAKE_CURRENT_BINARY_DIR}/window_vert.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_sgsr_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_fsr1_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_lanczos_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_stretch_frag.h
        ${CMAKE_CURRENT_BINARY_DIR}/window_postfx_frag.h
)

set_target_properties(vulkan_renderer PROPERTIES
        CXX_STANDARD 20
        CXX_STANDARD_REQUIRED ON
        CXX_EXTENSIONS OFF
)

target_compile_options(vulkan_renderer PRIVATE
        -Wall -Wextra -fvisibility=hidden
)

target_compile_definitions(vulkan_renderer PRIVATE LSFG_DXBC_TRANSLATION=1)

target_link_libraries(vulkan_renderer
        lsfg_dxbc
        wfg
        zerofg_host
        log
        android
        vulkan
        adrenotools
        dl
        atomic
)



# Implicit Vulkan layer for present frame pacing and 1-frame GPU queue limit.
add_library(VkLayer_vulkan_pacer SHARED vulkan_pacer/pacer_layer.cpp)
set_target_properties(VkLayer_vulkan_pacer PROPERTIES CXX_STANDARD 17 CXX_STANDARD_REQUIRED ON)
target_compile_options(VkLayer_vulkan_pacer PRIVATE -Wall -Wextra -fvisibility=hidden)

# A separate native X11 session. Its core and renderer have no per-frame Java callbacks.
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/ludashix11
                 ${CMAKE_CURRENT_BINARY_DIR}/ludashix11)

add_subdirectory(ludashi-steam-client)
add_dependencies(winlator ludashisteam_rust_build)
# Package the optional backend through a separate native target. The emulator core
# must not load Steam as a DT_NEEDED dependency when the feature is disabled.
add_library(steam_optional SHARED steam_optional.c)
target_link_options(steam_optional PRIVATE "-Wl,--no-as-needed")
target_link_libraries(steam_optional ludashisteam)
add_dependencies(steam_optional ludashisteam_rust_build)
