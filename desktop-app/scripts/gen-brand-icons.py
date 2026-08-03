"""从品牌线稿生成应用图标源与悬浮球头像。"""
from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw, ImageOps

SRC = Path(
    r"C:\Users\lenovo\.cursor\projects\d-xly-306-token\assets"
    r"\c__Users_lenovo_AppData_Roaming_Cursor_User_workspaceStorage_"
    r"f442d29a6b60c566a355c0cc5c1bb00b_images_high-level-description-a-minimal-futuris_"
    r"GZyoTkaEV0K79NLmEphRLA_ZLuGtxcUTTmzdaT5XMsfbw-a53eec1f-ef54-48b8-9927-55ecab18cafa.png"
)
ASSETS = Path(__file__).resolve().parents[1] / "src" / "assets"
ICONS = Path(__file__).resolve().parents[1] / "src-tauri" / "icons"


def trim_mark(img: Image.Image) -> Image.Image:
    gray = ImageOps.grayscale(img.convert("RGBA"))
    bw = gray.point(lambda p: 0 if p < 240 else 255)
    inv = ImageOps.invert(bw)
    bbox = inv.getbbox()
    if not bbox:
        return img
    w, h = img.size
    pad = int(max(w, h) * 0.04)
    l, t, r, b = bbox
    l = max(0, l - pad)
    t = max(0, t - pad)
    r = min(w, r + pad)
    b = min(h, b + pad)
    return img.crop((l, t, r, b))


def to_white_ink(mark: Image.Image) -> Image.Image:
    gray = ImageOps.grayscale(mark.convert("RGBA"))
    alpha = gray.point(lambda p: 255 - p)
    white = Image.new("RGBA", mark.size, (255, 255, 255, 0))
    white.putalpha(alpha)
    return white


def fit_on_canvas(
    mark: Image.Image,
    size: int,
    bg: tuple[int, int, int, int],
    *,
    white_ink: bool = False,
    margin_ratio: float = 0.18,
) -> Image.Image:
    canvas = Image.new("RGBA", (size, size), bg)
    mw, mh = mark.size
    max_side = int(size * (1 - 2 * margin_ratio))
    scale = min(max_side / mw, max_side / mh)
    nw = max(1, int(mw * scale))
    nh = max(1, int(mh * scale))
    resample = getattr(getattr(Image, "Resampling", Image), "LANCZOS", Image.LANCZOS)
    m = mark.resize((nw, nh), resample)
    if white_ink:
        m = to_white_ink(m)
    x = (size - nw) // 2
    y = (size - nh) // 2
    canvas.paste(m, (x, y), m)
    return canvas


def apply_circle(img: Image.Image) -> Image.Image:
    size = img.size[0]
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
    out = img.copy()
    out.putalpha(mask)
    return out


def apply_rounded_rect(img: Image.Image, radius_ratio: float = 0.22) -> Image.Image:
    """四角圆角遮罩：任务栏/品牌方标不再出现硬直角。"""
    size = img.size[0]
    radius = max(1, int(size * radius_ratio))
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    # 兼容旧版 Pillow（无 rounded_rectangle）
    if hasattr(draw, "rounded_rectangle"):
        draw.rounded_rectangle((0, 0, size - 1, size - 1), radius=radius, fill=255)
    else:
        r = radius
        draw.rectangle((r, 0, size - 1 - r, size - 1), fill=255)
        draw.rectangle((0, r, size - 1, size - 1 - r), fill=255)
        draw.pieslice((0, 0, 2 * r, 2 * r), 180, 270, fill=255)
        draw.pieslice((size - 1 - 2 * r, 0, size - 1, 2 * r), 270, 360, fill=255)
        draw.pieslice((0, size - 1 - 2 * r, 2 * r, size - 1), 90, 180, fill=255)
        draw.pieslice(
            (size - 1 - 2 * r, size - 1 - 2 * r, size - 1, size - 1), 0, 90, fill=255
        )
    out = img.copy()
    out.putalpha(mask)
    return out


def main() -> None:
    ASSETS.mkdir(parents=True, exist_ok=True)
    ICONS.mkdir(parents=True, exist_ok=True)

    mark = trim_mark(Image.open(SRC).convert("RGBA"))

    # Windows/任务栏：浅底黑标 + 圆角（系统图标本身不会吃 CSS border-radius）
    icon_src = fit_on_canvas(mark, 1024, (250, 250, 252, 255), margin_ratio=0.16)
    icon_src = apply_rounded_rect(icon_src, 0.28)
    icon_path = ICONS / "app-icon-source.png"
    icon_src.save(icon_path)

    # 悬浮球：深色圆底 + 白标（与现有 .ball background 一致）
    ball = fit_on_canvas(
        mark, 512, (26, 26, 26, 255), white_ink=True, margin_ratio=0.20
    )
    ball = apply_circle(ball)
    ball_path = ASSETS / "avatar-bot.png"
    ball.save(ball_path)

    # 界面品牌方标：同样圆角，避免白底硬直角
    brand = fit_on_canvas(mark, 512, (255, 255, 255, 255), margin_ratio=0.12)
    brand = apply_rounded_rect(brand, 0.28)
    brand.save(ASSETS / "brand-mark.png")

    print("OK", icon_path)
    print("OK", ball_path)
    print("OK", ASSETS / "brand-mark.png")


if __name__ == "__main__":
    main()
