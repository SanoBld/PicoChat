# Pictures and videos of the website

They show the real app with a real local model answering, drawn off screen by a test:
`shared/src/desktopTest/kotlin/com/picochat/app/SiteShots.kt`. The test does nothing unless `PICO_SHOTS` is set.

1. Build the engine for this computer (see *Build* in the main README):

   ```
   cmake -S native/desktop -B native/build -DCMAKE_BUILD_TYPE=Release -DPICO_OUT=$PWD/desktopApp/native-libs/linux-x64
   cmake --build native/build --config Release
   ```

2. Get `Qwen3-4B-Instruct-2507-Q4_K_M.gguf` (2.5 GB), the model named on the site.

3. Take the pictures. ffmpeg is needed, and Xvfb on a computer without a screen. Leave the computer alone meanwhile:
   the videos are filmed in real time and the site says so.

   ```
   export PICO_SHOTS=/tmp/shots PICO_TEST_GGUF=/path/to/Qwen3-4B-Instruct-2507-Q4_K_M.gguf
   export LD_LIBRARY_PATH=$PWD/desktopApp/native-libs/linux-x64
   rm -rf shared/build/test-data
   ./gradlew :shared:desktopTest --tests '*SiteShots*' --rerun
   ```

   Without the `rm`, the chats of earlier takes show in the pictures. Without `--rerun`, Gradle may skip the test.

   `PICO_SHOTS_ONLY=table,code` takes a few scenes only, `PICO_SHOTS_LANG=en` uses another language.

4. Look at them, then put them in the site:

   ```
   python tools/site-shots/make.py /tmp/shots
   ```

The greeting on the home page follows the clock: run with another `TZ` if it is night where you are.

The scenes are at the end of `SiteShots.kt`. A new picture also needs its line in `site/index.html` and its
description in `site/i18n/*.js`.
