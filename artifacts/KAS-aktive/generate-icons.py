from PIL import Image
import os

ICON_SRC = "icon.png"
ANDROID_RES = "android/app/src/main/res"

# Android adaptive icon sizes (foreground/background are 108dp with 72dp safe zone)
MIPMAP_SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}

# Adaptive icon foreground (108dp padded)
ADAPTIVE_SIZES = {
    "mipmap-mdpi": 108,
    "mipmap-hdpi": 162,
    "mipmap-xhdpi": 216,
    "mipmap-xxhdpi": 324,
    "mipmap-xxxhdpi": 432,
}

img = Image.open(ICON_SRC).convert("RGBA")

# Make it square (crop center)
w, h = img.size
side = min(w, h)
left = (w - side) // 2
top = (h - side) // 2
img = img.crop((left, top, left + side, top + side))

# Generate standard launcher icons (ic_launcher.png)
for folder, size in MIPMAP_SIZES.items():
    out_dir = os.path.join(ANDROID_RES, folder)
    os.makedirs(out_dir, exist_ok=True)
    resized = img.resize((size, size), Image.LANCZOS)
    # Save as PNG
    resized.save(os.path.join(out_dir, "ic_launcher.png"), "PNG")
    # Also round version
    resized.save(os.path.join(out_dir, "ic_launcher_round.png"), "PNG")
    print(f"  {folder}/ic_launcher.png ({size}x{size})")

# Generate adaptive icon foreground
for folder, size in ADAPTIVE_SIZES.items():
    out_dir = os.path.join(ANDROID_RES, folder)
    os.makedirs(out_dir, exist_ok=True)
    # Create foreground with padding (icon fills ~66% of the canvas)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    icon_size = int(size * 0.72)  # 72dp safe zone out of 108dp
    icon_resized = img.resize((icon_size, icon_size), Image.LANCZOS)
    offset = (size - icon_size) // 2
    canvas.paste(icon_resized, (offset, offset), icon_resized)
    canvas.save(os.path.join(out_dir, "ic_launcher_foreground.png"), "PNG")
    print(f"  {folder}/ic_launcher_foreground.png ({size}x{size})")

# Generate play store icon (512x512)
store_icon = img.resize((512, 512), Image.LANCZOS)
store_icon.save(os.path.join(ANDROID_RES, "ic_launcher-playstore.png"), "PNG")
print("  ic_launcher-playstore.png (512x512)")

print("\nDone! Icons generated.")
