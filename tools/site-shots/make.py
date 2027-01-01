"""
Turns what SiteShots.kt photographed and filmed into the pictures and videos of the site.

    python tools/site-shots/make.py RAW_FOLDER

Writes site/assets/img/<name>.webp, site/assets/video/<name>.mp4 with its first picture <name>.webp. Needs Pillow and ffmpeg. See README.md next to this file.
"""
import subprocess
import sys
from pathlib import Path

from PIL import Image

SITE = Path(__file__).resolve().parents[2] / "site" / "assets"
STILLS = ["home", "chat", "code", "chats", "light", "memory", "sync", "look", "settings", "model", "library", "updates", "project", "chatset", "store", "doc", "3d"]
VIDEOS = {"phone": 640, "desktop": 1440}  # name: width on the site


def main():
    raw = Path(sys.argv[1])
    for name in STILLS:
        Image.open(raw / f"{name}.png").convert("RGB").save(SITE / "img" / f"{name}.webp", quality=86, method=6)
    # the model store without its list from the Internet, which is not filled when there is no network
    models = Image.open(raw / "models.png").convert("RGB")
    models.crop((0, 0, models.width, models.width * 5 // 4)).save(SITE / "img" / "models-top.webp", quality=86, method=6)

    for name, width in VIDEOS.items():
        out = SITE / "video" / f"{name}.mp4"
        # same length and same speed as filmed: only the size and the weight change
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", raw / f"{name}.mp4", "-vf", f"scale={width}:-2:flags=lanczos",
                        "-c:v", "libx264", "-preset", "slow", "-crf", "25", "-pix_fmt", "yuv420p", "-movflags", "+faststart", "-an", out], check=True)
        first = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", out, "-frames:v", "1", "-f", "image2pipe", "-c:v", "png", "-"], check=True, capture_output=True).stdout
        still = out.with_suffix(".png")
        still.write_bytes(first)
        Image.open(still).convert("RGB").save(out.with_suffix(".webp"), quality=86, method=6)
        still.unlink()


if __name__ == "__main__":
    main()
