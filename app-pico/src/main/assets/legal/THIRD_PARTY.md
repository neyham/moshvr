# Third-party code and licenses (PICO OS 6 Spatial build)

moshVR itself is GPLv3. The PICO OS 6 Spatial build (`:app-pico`) incorporates:

| Component | Origin | License | Notes |
|---|---|---|---|
| terminal-emulator, terminal-view | termux/termux-app @ `3df69d1` | GPLv3 | vendored |
| mosh (client frontend + core static libs) | mobile-shell/mosh @ `9c4e59a` | GPLv3 | compiled to `libmosh_client.so` |
| mosh Android prebuilt deps | rjyo/mosh-android v1.0.0 | GPLv3 / BSD / Apache 2.0 / MIT-X11 | protobuf, abseil, ncurses |
| sshlib | connectbot/sshlib 2.2.23 | BSD 3-Clause | |
| OpenSSL libcrypto 3.5.8 | OpenSSL | Apache 2.0 | |
| PICO Spatial SDK | Volcengine Maven `com.pico.spatial:bom:6.3.4` | PICO Developer SDK License | `core`, `ui:platform`, `ui:foundation`, `ui:design`, `sense`, `tracking` |
| OkHttp, kotlinx.serialization, kotlinx.coroutines, AndroidX | Maven Central / Google | Apache 2.0 | |
| xterm-256color terminfo | ncurses | MIT-X11 | bundled in `core/src/main/assets/terminfo` |
| JetBrains Mono Nerd Font Mono | ryanoasis/nerd-fonts | OFL-1.1 | bundled in `core/src/main/assets/fonts/` |

Meta Spatial SDK is NOT included in the PICO OS 6 Spatial APK.
