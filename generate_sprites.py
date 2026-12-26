#!/usr/bin/env python3
import json
import math
import os
from PIL import Image, ImageDraw

OUT_ROOT = "/workspace/PocketMischief/AndroidProject/app/src/main/assets/characters"
PREVIEW_PATH = "/workspace/PocketMischief/sprite_preview.png"
FRAME = 128

CHARACTERS = [
    {
        "id": "cat_momo",
        "displayName": "치즈냥 모모",
        "description": "장난기 가득한 따뜻한 치즈 태비 고양이",
        "body": (245, 158, 61, 255),
        "body_dark": (212, 118, 32, 255),
        "stripe": (196, 98, 22, 255),
        "belly": (255, 243, 214, 255),
        "muzzle": (255, 246, 224, 255),
        "paw": (255, 243, 214, 255),
        "ear_inner": (247, 152, 178, 255),
        "nose": (242, 116, 148, 255),
        "blush": (255, 145, 165, 140),
        "eye": (45, 30, 22, 255),
        "eye_iris": (92, 58, 30, 255),
        "outline": (61, 35, 20, 255),
        "pattern": "tabby",
    },
    {
        "id": "cat_luna",
        "displayName": "턱시도냥 루나",
        "description": "새침하지만 호기심 많은 턱시도 고양이",
        "body": (48, 50, 62, 255),
        "body_dark": (34, 36, 46, 255),
        "stripe": (70, 74, 92, 255),
        "belly": (248, 250, 252, 255),
        "muzzle": (248, 250, 252, 255),
        "paw": (248, 250, 252, 255),
        "ear_inner": (242, 148, 174, 255),
        "nose": (244, 132, 160, 255),
        "blush": (255, 145, 170, 120),
        "eye": (24, 24, 30, 255),
        "eye_iris": (250, 204, 21, 255),
        "outline": (20, 21, 28, 255),
        "pattern": "tuxedo",
    },
    {
        "id": "cat_coco",
        "displayName": "삼색냥 코코",
        "description": "포근하고 엉뚱한 매력의 삼색 고양이",
        "body": (250, 247, 242, 255),
        "body_dark": (232, 224, 212, 255),
        "stripe": (242, 140, 40, 255),
        "patch2": (78, 52, 46, 255),
        "belly": (255, 253, 250, 255),
        "muzzle": (255, 253, 250, 255),
        "paw": (255, 253, 250, 255),
        "ear_inner": (246, 152, 178, 255),
        "nose": (242, 120, 150, 255),
        "blush": (255, 145, 168, 135),
        "eye": (42, 28, 22, 255),
        "eye_iris": (110, 74, 42, 255),
        "outline": (59, 38, 29, 255),
        "pattern": "calico",
    },
]

ANIM_SPECS = [
    ("idle", 6, 8, True),
    ("walk", 8, 12, True),
    ("jump", 6, 12, False),
    ("loaf", 4, 6, True),
    ("sleep", 4, 4, True),
    ("angry", 4, 10, True),
    ("dragged", 4, 10, True),
    ("peek", 4, 8, True),
    ("bite", 6, 14, True),
]


def draw_thick_curve(draw, pts, fill, outline, width=10, outline_w=3):
    for i in range(len(pts) - 1):
        draw.line([pts[i], pts[i + 1]], fill=outline, width=width + outline_w * 2, joint="curve")
    for p in pts:
        r = (width + outline_w * 2) / 2
        draw.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=outline)
    for i in range(len(pts) - 1):
        draw.line([pts[i], pts[i + 1]], fill=fill, width=width, joint="curve")
    for p in pts:
        r = width / 2
        draw.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=fill)


def draw_ear(draw, base_x, base_y, tip_x, tip_y, side, c):
    # side: -1 left, +1 right
    p1 = (base_x - side * 12, base_y + 4)
    p2 = (base_x + side * 10, base_y - 4)
    p3 = (tip_x, tip_y)
    ear_fill = c["body"]
    if c["pattern"] == "calico":
        ear_fill = c["stripe"] if side < 0 else c["patch2"]
    draw.polygon([p1, p2, p3], fill=ear_fill, outline=c["outline"], width=3)
    # inner ear
    ip1 = (base_x - side * 6, base_y + 1)
    ip2 = (base_x + side * 5, base_y - 3)
    ip3 = (tip_x * 0.65 + base_x * 0.35, tip_y * 0.65 + base_y * 0.35)
    draw.polygon([ip1, ip2, ip3], fill=c["ear_inner"])


def draw_head_markings(draw, cx, cy, rx, ry, c):
    if c["pattern"] == "tabby":
        # Forehead M-stripes
        for dx in (-7, 0, 7):
            h = 10 if dx == 0 else 8
            draw.line([(cx + dx, cy - ry + 4), (cx + dx, cy - ry + 4 + h)], fill=c["stripe"], width=3)
        # Cheek stripes
        for side in (-1, 1):
            for dy in (-2, 5):
                x1 = cx + side * (rx - 3)
                x2 = cx + side * (rx - 12)
                draw.line([(x1, cy + dy), (x2, cy + dy + 1)], fill=c["stripe"], width=3)
    elif c["pattern"] == "calico":
        # Cute orange patch on left forehead, dark brown patch on right temple
        draw.pieslice([cx - rx + 2, cy - ry + 2, cx + 6, cy + 4], 175, 295, fill=c["stripe"])
        draw.pieslice([cx - 2, cy - ry + 2, cx + rx - 2, cy + 6], 255, 360, fill=c["patch2"])
    elif c["pattern"] == "tuxedo":
        # White muzzle mask
        draw.ellipse([cx - 17, cy + 2, cx + 17, cy + ry - 1], fill=c["muzzle"])


def draw_eyes(draw, cx, cy, mode, c, look_dx=0):
    ex_off = 13
    ey = cy - 1
    for side in (-1, 1):
        ex = cx + side * ex_off
        if mode == "normal":
            # Cute big glossy eyes
            r = 6
            if c["pattern"] == "tuxedo":
                draw.ellipse([ex - r, ey - r, ex + r, ey + r], fill=c["eye_iris"], outline=c["outline"], width=2)
                draw.ellipse([ex - 3 + look_dx, ey - 4, ex + 3 + look_dx, ey + 4], fill=c["eye"])
            else:
                draw.ellipse([ex - r, ey - r, ex + r, ey + r], fill=c["eye"])
            draw.ellipse([ex - 3 + look_dx, ey - 4, ex + 0 + look_dx, ey - 1], fill=(255, 255, 255, 255))
            draw.ellipse([ex + 1 + look_dx, ey + 1, ex + 3 + look_dx, ey + 3], fill=(255, 255, 255, 210))
        elif mode == "blink" or mode == "sleep":
            draw.arc([ex - 6, ey - 3, ex + 6, ey + 5], 15, 165, fill=c["outline"], width=3)
        elif mode == "happy":
            draw.arc([ex - 6, ey - 5, ex + 6, ey + 4], 195, 345, fill=c["outline"], width=3)
        elif mode == "angry":
            r = 6
            draw.ellipse([ex - r, ey - r, ex + r, ey + r], fill=(255, 240, 120, 255), outline=c["outline"], width=2)
            # Slit pupil
            draw.ellipse([ex - 2, ey - 5, ex + 2, ey + 5], fill=c["eye"])
            # Slanted angry brow
            if side < 0:
                draw.line([(ex - 7, ey - 8), (ex + 7, ey - 3)], fill=c["outline"], width=3)
            else:
                draw.line([(ex + 7, ey - 8), (ex - 7, ey - 3)], fill=c["outline"], width=3)
        elif mode == "surprised":
            r = 7
            draw.ellipse([ex - r, ey - r, ex + r, ey + r], fill=(255, 255, 255, 255), outline=c["outline"], width=2)
            draw.ellipse([ex - 3, ey - 3, ex + 3, ey + 3], fill=c["eye"])
            draw.ellipse([ex - 4, ey - 4, ex - 2, ey - 2], fill=(255, 255, 255, 255))


def draw_whiskers_and_mouth(draw, cx, cy, mouth_mode, c):
    # Blush
    for side in (-1, 1):
        bx = cx + side * 19
        by = cy + 6
        draw.ellipse([bx - 5, by - 3, bx + 5, by + 3], fill=c["blush"])
    # Whiskers
    for side in (-1, 1):
        wx = cx + side * 24
        draw.line([(wx, cy + 2), (wx + side * 11, cy)], fill=c["outline"], width=2)
        draw.line([(wx, cy + 6), (wx + side * 11, cy + 7)], fill=c["outline"], width=2)
    # Nose
    ny = cy + 4
    draw.polygon([(cx - 4, ny - 1), (cx + 4, ny - 1), (cx, ny + 3)], fill=c["nose"])
    # Mouth
    if mouth_mode == "cute":
        draw.arc([cx - 7, ny + 1, cx, ny + 8], 10, 170, fill=c["outline"], width=2)
        draw.arc([cx, ny + 1, cx + 7, ny + 8], 10, 170, fill=c["outline"], width=2)
    elif mouth_mode == "open_small":
        draw.ellipse([cx - 4, ny + 3, cx + 4, ny + 10], fill=(235, 95, 115, 255), outline=c["outline"], width=2)
    elif mouth_mode == "angry":
        draw.polygon([(cx - 8, ny + 8), (cx - 4, ny + 3), (cx, ny + 6), (cx + 4, ny + 3), (cx + 8, ny + 8)],
                     fill=(230, 85, 105, 255), outline=c["outline"], width=2)
        # tiny fangs
        draw.polygon([(cx - 6, ny + 4), (cx - 4, ny + 8), (cx - 2, ny + 4)], fill=(255, 255, 255, 255))
        draw.polygon([(cx + 2, ny + 4), (cx + 4, ny + 8), (cx + 6, ny + 4)], fill=(255, 255, 255, 255))
    elif mouth_mode == "chomp_wide":
        # Big wide open chomping mouth!
        draw.ellipse([cx - 14, ny + 1, cx + 14, ny + 22], fill=(220, 68, 92, 255), outline=c["outline"], width=3)
        # Tongue
        draw.ellipse([cx - 8, ny + 11, cx + 8, ny + 21], fill=(255, 145, 165, 255))
        # Cute sharp fangs top & bottom
        draw.polygon([(cx - 10, ny + 3), (cx - 7, ny + 11), (cx - 4, ny + 3)], fill=(255, 255, 255, 255), outline=c["outline"], width=1)
        draw.polygon([(cx + 4, ny + 3), (cx + 7, ny + 11), (cx + 10, ny + 3)], fill=(255, 255, 255, 255), outline=c["outline"], width=1)
        draw.polygon([(cx - 8, ny + 20), (cx - 5, ny + 14), (cx - 2, ny + 20)], fill=(255, 255, 255, 255), outline=c["outline"], width=1)
        draw.polygon([(cx + 2, ny + 20), (cx + 5, ny + 14), (cx + 8, ny + 20)], fill=(255, 255, 255, 255), outline=c["outline"], width=1)
    elif mouth_mode == "chomp_snap":
        draw.rectangle([cx - 13, ny + 4, cx + 13, ny + 12], fill=(255, 255, 255, 255), outline=c["outline"], width=2)
        draw.line([(cx - 13, ny + 8), (cx + 13, ny + 8)], fill=c["outline"], width=2)
        for dx in (-8, -3, 3, 8):
            draw.line([(cx + dx, ny + 4), (cx + dx, ny + 12)], fill=c["outline"], width=2)


def draw_head(draw, cx, cy, c, eye_mode="normal", mouth_mode="cute", ear_tilt=0, look_dx=0, puff=False):
    rx, ry = (30, 25) if not puff else (33, 27)
    # Ears
    draw_ear(draw, cx - 18, cy - 16, cx - 26 - ear_tilt, cy - 38 + abs(ear_tilt) * 0.6, -1, c)
    draw_ear(draw, cx + 18, cy - 16, cx + 26 + ear_tilt, cy - 38 + abs(ear_tilt) * 0.6, 1, c)
    # Head base
    draw.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], fill=c["body"], outline=c["outline"], width=3)
    draw_head_markings(draw, cx, cy, rx, ry, c)
    # Re-stroke head outline cleanly
    draw.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], outline=c["outline"], width=3)
    draw_eyes(draw, cx, cy, eye_mode, c, look_dx=look_dx)
    draw_whiskers_and_mouth(draw, cx, cy, mouth_mode, c)


def draw_paw(draw, x, y, r, c):
    draw.ellipse([x - r, y - r * 0.85, x + r, y + r * 0.85], fill=c["paw"], outline=c["outline"], width=3)


def draw_shadow(draw, cx, y, rx, ry=6, alpha=55):
    draw.ellipse([cx - rx, y - ry, cx + rx, y + ry], fill=(30, 20, 15, alpha))


def render_frame(c, anim, idx, total):
    img = Image.new("RGBA", (FRAME, FRAME), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    t = idx / float(total)
    phase = t * 2 * math.pi

    if anim == "idle":
        bob = math.sin(phase) * 2.0
        tail_sway = math.sin(phase) * 10
        draw_shadow(draw, 64, 112, 30)
        # Tail
        tail_pts = [(86, 98), (102, 88 + tail_sway * 0.4), (108 + tail_sway * 0.6, 68)]
        draw_thick_curve(draw, tail_pts, c["body"], c["outline"], width=9)
        # Body
        draw.ellipse([36, 68 + bob, 92, 112], fill=c["body"], outline=c["outline"], width=3)
        draw.ellipse([48, 76 + bob, 80, 108], fill=c["belly"])
        if c["pattern"] == "calico":
            draw.ellipse([72, 74 + bob, 90, 96], fill=c["stripe"])
        draw.ellipse([36, 68 + bob, 92, 112], outline=c["outline"], width=3)
        # Paws
        draw_paw(draw, 50, 109, 8, c)
        draw_paw(draw, 78, 109, 8, c)
        eye_mode = "blink" if idx == 4 else "normal"
        draw_head(draw, 64, 52 + bob, c, eye_mode=eye_mode, mouth_mode="cute")

    elif anim == "walk":
        bob = abs(math.sin(phase)) * -5.0
        leg_swing = math.sin(phase) * 10
        tail_bob = math.cos(phase) * 8
        draw_shadow(draw, 64, 112, 32)
        # Tail behind
        tail_pts = [(32, 86 + bob), (18, 76 + tail_bob), (14, 58 + tail_bob)]
        draw_thick_curve(draw, tail_pts, c["body"], c["outline"], width=9)
        # Back legs
        draw_paw(draw, 44 - leg_swing * 0.8, 106, 7, c)
        draw_paw(draw, 76 + leg_swing * 0.8, 106, 7, c)
        # Body slightly horizontal
        draw.ellipse([30, 68 + bob, 94, 105 + bob], fill=c["body"], outline=c["outline"], width=3)
        draw.ellipse([42, 82 + bob, 84, 102 + bob], fill=c["belly"])
        if c["pattern"] == "calico":
            draw.ellipse([36, 70 + bob, 58, 90 + bob], fill=c["patch2"])
            draw.ellipse([60, 72 + bob, 80, 90 + bob], fill=c["stripe"])
        draw.ellipse([30, 68 + bob, 94, 105 + bob], outline=c["outline"], width=3)
        # Front legs
        draw_paw(draw, 52 + leg_swing, 108, 8, c)
        draw_paw(draw, 84 - leg_swing, 108, 8, c)
        draw_head(draw, 74, 52 + bob, c, eye_mode="normal", mouth_mode="cute", look_dx=2)

    elif anim == "jump":
        # 0: crouch, 1: launch, 2: peak, 3: peak2, 4: descend, 5: land squash
        heights = [6, -10, -24, -22, -8, 5]
        h = heights[idx]
        squash = 1.0
        if idx in (0, 5):
            squash = 0.88
        draw_shadow(draw, 64, 114, max(14, 30 + h * 0.6), alpha=max(20, 55 + int(h)))
        tail_pts = [(84, 92 + h), (102, 98 + h * 0.5), (112, 84 + h * 0.4)]
        draw_thick_curve(draw, tail_pts, c["body"], c["outline"], width=9)
        by1 = 68 + h + (1 - squash) * 20
        by2 = 110 + h
        draw.ellipse([38, by1, 90, by2], fill=c["body"], outline=c["outline"], width=3)
        draw.ellipse([50, by1 + 8, 78, by2 - 4], fill=c["belly"])
        draw.ellipse([38, by1, 90, by2], outline=c["outline"], width=3)
        paw_y = 108 + h if idx in (0, 5) else 102 + h
        draw_paw(draw, 46, paw_y, 8, c)
        draw_paw(draw, 82, paw_y, 8, c)
        eye_mode = "happy" if idx in (2, 3) else "normal"
        mouth_mode = "open_small" if idx in (1, 2, 3) else "cute"
        draw_head(draw, 64, 52 + h + (1 - squash) * 14, c, eye_mode=eye_mode, mouth_mode=mouth_mode)

    elif anim == "loaf":
        bob = math.sin(phase) * 1.5
        draw_shadow(draw, 64, 110, 42, ry=7)
        # Cozy bread loaf body
        draw.rounded_rectangle([22, 64 + bob, 106, 108], radius=24, fill=c["body"], outline=c["outline"], width=3)
        if c["pattern"] == "tabby":
            for sx in (42, 56, 70):
                draw.line([(sx, 66 + bob), (sx - 3, 79 + bob)], fill=c["stripe"], width=4)
        elif c["pattern"] == "calico":
            draw.ellipse([26, 68 + bob, 56, 98], fill=c["stripe"])
            draw.ellipse([72, 68 + bob, 100, 96], fill=c["patch2"])
        draw.rounded_rectangle([22, 64 + bob, 106, 108], radius=24, outline=c["outline"], width=3)
        # Curled tail tucked on side
        tail_pts = [(100, 98), (112, 96), (110, 86 + bob)]
        draw_thick_curve(draw, tail_pts, c["body"], c["outline"], width=8)
        # Tucked little front paw bumps
        draw_paw(draw, 54, 104, 6, c)
        draw_paw(draw, 72, 104, 6, c)
        eye_mode = "blink" if idx in (1, 2) else "happy"
        draw_head(draw, 64, 60 + bob, c, eye_mode=eye_mode, mouth_mode="cute")

    elif anim == "sleep":
        breathe = math.sin(phase) * 2.5
        draw_shadow(draw, 64, 110, 44, ry=7)
        # Curled sleeping ball
        draw.ellipse([20, 62 - breathe, 108, 110], fill=c["body"], outline=c["outline"], width=3)
        if c["pattern"] == "calico":
            draw.ellipse([28, 66 - breathe, 62, 96], fill=c["stripe"])
            draw.ellipse([74, 68 - breathe, 102, 98], fill=c["patch2"])
        elif c["pattern"] == "tabby":
            for sx in (48, 62, 76):
                draw.line([(sx, 64 - breathe), (sx - 4, 80 - breathe)], fill=c["stripe"], width=4)
        draw.ellipse([20, 62 - breathe, 108, 110], outline=c["outline"], width=3)
        # Tail wrapped around front
        tail_pts = [(94, 102), (72, 108), (48, 104)]
        draw_thick_curve(draw, tail_pts, c["body"], c["outline"], width=9)
        draw_head(draw, 54, 78 - breathe * 0.5, c, eye_mode="sleep", mouth_mode="cute")
        # Floating Zzz
        z_y = 34 - (idx * 5)
        z_x = 84 + (idx * 3)
        draw.line([(z_x, z_y), (z_x + 12, z_y), (z_x, z_y + 12), (z_x + 12, z_y + 12)], fill=(90, 130, 220, 230), width=3)
        z2_x, z2_y = z_x + 14, z_y - 12
        draw.line([(z2_x, z2_y), (z2_x + 8, z2_y), (z2_x, z2_y + 8), (z2_x + 8, z2_y + 8)], fill=(120, 160, 240, 200), width=2)

    elif anim == "angry":
        shake = (-2 if idx % 2 == 0 else 2)
        draw_shadow(draw, 64, 112, 34)
        # Spiky puffed tail
        tail_pts = [(88 + shake, 94), (108 + shake, 78), (110 + shake, 50)]
        draw_thick_curve(draw, tail_pts, c["body"], c["outline"], width=13)
        # Puffed arched body
        draw.ellipse([32 + shake, 64, 96 + shake, 110], fill=c["body"], outline=c["outline"], width=3)
        draw.ellipse([48 + shake, 76, 80 + shake, 106], fill=c["belly"])
        draw.ellipse([32 + shake, 64, 96 + shake, 110], outline=c["outline"], width=3)
        draw_paw(draw, 46 + shake, 108, 8, c)
        draw_paw(draw, 82 + shake, 108, 8, c)
        draw_head(draw, 64 + shake, 50, c, eye_mode="angry", mouth_mode="angry", ear_tilt=12, puff=True)
        # Pulsing red comic anger mark
        ax, ay = 98, 22 + (idx % 2) * 2
        red = (239, 68, 68, 255)
        draw.arc([ax - 10, ay - 10, ax, ay], 0, 90, fill=red, width=3)
        draw.arc([ax + 2, ay - 10, ax + 12, ay], 90, 180, fill=red, width=3)
        draw.arc([ax - 10, ay + 2, ax, ay + 12], 270, 360, fill=red, width=3)
        draw.arc([ax + 2, ay + 2, ax + 12, ay + 12], 180, 270, fill=red, width=3)

    elif anim == "dragged":
        swing = math.sin(phase) * 8
        kick = math.sin(phase * 2) * 6
        # Dangling long body
        tail_pts = [(64 + swing * 0.6, 104), (72 + swing * 1.1, 116), (62 + swing * 1.3, 122)]
        draw_thick_curve(draw, tail_pts, c["body"], c["outline"], width=8)
        draw.rounded_rectangle([44 + swing * 0.4, 58, 84 + swing * 0.4, 110], radius=18, fill=c["body"], outline=c["outline"], width=3)
        draw.ellipse([52 + swing * 0.4, 68, 76 + swing * 0.4, 102], fill=c["belly"])
        draw.rounded_rectangle([44 + swing * 0.4, 58, 84 + swing * 0.4, 110], radius=18, outline=c["outline"], width=3)
        # Kicking dangling paws
        draw_paw(draw, 44 + swing * 0.5 - kick, 78, 7, c)
        draw_paw(draw, 84 + swing * 0.5 + kick, 78, 7, c)
        draw_paw(draw, 50 + swing * 0.7 + kick, 112, 7, c)
        draw_paw(draw, 78 + swing * 0.7 - kick, 112, 7, c)
        draw_head(draw, 64, 42, c, eye_mode="surprised", mouth_mode="open_small", ear_tilt=6)

    elif anim == "peek":
        rise = math.sin(phase) * 4
        look = -3 if idx < 2 else 3
        # Peeking from bottom edge!
        draw_head(draw, 64, 76 + rise, c, eye_mode="normal", mouth_mode="cute", look_dx=look)
        # Two cute paws gripping the bottom edge
        draw_paw(draw, 36, 108, 10, c)
        draw_paw(draw, 92, 108, 10, c)

    elif anim == "bite":
        # 0,1: wide open chomp approaching; 2: snap shut!; 3,4: wide open again; 5: snap!
        wide = idx in (0, 1, 3, 4)
        lunge_y = -6 if wide else 4
        # Body lunging upward
        draw.ellipse([34, 74 + lunge_y, 94, 118 + lunge_y], fill=c["body"], outline=c["outline"], width=3)
        draw.ellipse([48, 82 + lunge_y, 80, 112 + lunge_y], fill=c["belly"])
        draw.ellipse([34, 74 + lunge_y, 94, 118 + lunge_y], outline=c["outline"], width=3)
        # Grabbing paws raised up
        draw_paw(draw, 38, 78 + lunge_y, 9, c)
        draw_paw(draw, 90, 78 + lunge_y, 9, c)
        mouth = "chomp_wide" if wide else "chomp_snap"
        eye = "normal" if wide else "happy"
        draw_head(draw, 64, 52 + lunge_y, c, eye_mode=eye, mouth_mode=mouth, ear_tilt=4 if wide else 8)
        # Action chomp lines on snap frames
        if not wide:
            for angle_deg in (-150, -120, -60, -30, 25, 155):
                rad = math.radians(angle_deg)
                x1 = 64 + math.cos(rad) * 40
                y1 = 56 + math.sin(rad) * 40
                x2 = 64 + math.cos(rad) * 52
                y2 = 56 + math.sin(rad) * 52
                draw.line([(x1, y1), (x2, y2)], fill=(255, 195, 45, 255), width=3)

    return img


def main():
    os.makedirs(OUT_ROOT, exist_ok=True)
    preview_rows = []

    for c in CHARACTERS:
        char_dir = os.path.join(OUT_ROOT, c["id"])
        os.makedirs(char_dir, exist_ok=True)
        anim_meta = {}
        row_thumbs = []

        for anim_name, frames, fps, loop in ANIM_SPECS:
            strip = Image.new("RGBA", (FRAME * frames, FRAME), (0, 0, 0, 0))
            for i in range(frames):
                fr = render_frame(c, anim_name, i, frames)
                strip.paste(fr, (i * FRAME, 0))
                if i == 0:
                    row_thumbs.append(fr)
            strip.save(os.path.join(char_dir, f"{anim_name}.png"))
            anim_meta[anim_name] = {
                "file": f"{anim_name}.png",
                "frames": frames,
                "fps": fps,
                "loop": loop,
            }

        meta = {
            "characterId": c["id"],
            "displayName": c["displayName"],
            "description": c["description"],
            "frameWidth": FRAME,
            "frameHeight": FRAME,
            "animations": anim_meta,
        }
        with open(os.path.join(char_dir, "animations.json"), "w", encoding="utf-8") as f:
            json.dump(meta, f, ensure_ascii=False, indent=2)

        preview_rows.append(row_thumbs)

    # Save a compact visual preview grid (3 chars x 9 animations)
    cols = len(ANIM_SPECS)
    rows = len(CHARACTERS)
    grid = Image.new("RGBA", (cols * 96, rows * 96), (245, 245, 248, 255))
    for r, row in enumerate(preview_rows):
        for col, im in enumerate(row):
            grid.alpha_composite(im.resize((96, 96), Image.Resampling.LANCZOS), (col * 96, r * 96))
    grid.save(PREVIEW_PATH)
    print(f"Generated {len(CHARACTERS)} characters x {len(ANIM_SPECS)} animations -> {OUT_ROOT}")


if __name__ == "__main__":
    main()
