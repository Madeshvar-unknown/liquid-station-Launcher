#!/usr/bin/env python3
"""Bake seamless 256x256 wallpaper LUTs for the Liquid Station Rust engine.

Outputs (raw tight-packed, no headers):
  water_normal.raw  RG8  256x256 (131072 bytes) dual-frequency wave derivatives, 128 neutral
  caustics.raw      R8   256x256 (65536 bytes)  seamless caustic shimmer
  clouds.raw        R8   256x256 (65536 bytes)  soft tileable cloud mask

Pure Python stdlib; deterministic so every rebuild produces identical bytes.
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

SIZE = 256
TAU = math.pi * 2.0


def clamp01(value: float) -> float:
    return 0.0 if value < 0.0 else 1.0 if value > 1.0 else value


def smoothstep(edge0: float, edge1: float, x: float) -> float:
    t = clamp01((x - edge0) / (edge1 - edge0))
    return t * t * (3.0 - 2.0 * t)


def lerp(a: float, b: float, t: float) -> float:
    return a + (b - a) * t


def hash2(ix: int, iy: int, seed: int) -> float:
    n = (ix * 374761393 + iy * 668265263 + seed * 2147483647) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    n ^= n >> 16
    return (n & 0xFFFFFF) / float(0xFFFFFF)


def tile_value_noise(x: float, y: float, period: int, seed: int) -> float:
    """Value noise on a lattice that wraps every `period` cells across the tile."""
    gx = x * period / SIZE
    gy = y * period / SIZE
    ix = math.floor(gx)
    iy = math.floor(gy)
    fx = gx - ix
    fy = gy - iy
    sx = fx * fx * (3.0 - 2.0 * fx)
    sy = fy * fy * (3.0 - 2.0 * fy)
    x0 = ix % period
    x1 = (ix + 1) % period
    y0 = iy % period
    y1 = (iy + 1) % period
    v00 = hash2(x0, y0, seed)
    v10 = hash2(x1, y0, seed)
    v01 = hash2(x0, y1, seed)
    v11 = hash2(x1, y1, seed)
    return lerp(lerp(v00, v10, sx), lerp(v01, v11, sx), sy)


def bake_water_normal() -> bytes:
    """Dual-frequency periodic wave height gradient encoded as RG8 normals (128 = neutral)."""
    # Dominant swell vectors plus a higher harmonic, all integer frequencies so the tile wraps.
    waves = (
        (0.55, 1.0, 2.0, 0.35),
        (0.34, -2.0, 1.0, 1.85),
        (0.22, 2.0, -3.0, 3.10),
        (0.14, 4.0, 3.0, 0.90),
        (0.09, -3.0, 5.0, 4.40),
    )
    raw = bytearray()
    for py in range(SIZE):
        v = TAU * py / SIZE
        for px in range(SIZE):
            u = TAU * px / SIZE
            dx = 0.0
            dy = 0.0
            for amp, kx, ky, phase in waves:
                c = math.cos(kx * u + ky * v + phase)
                dx += amp * kx * c
                dy += amp * ky * c
            # Normalize into a gentle slope range; 128 is neutral.
            nx = max(-1.0, min(1.0, dx * 0.46))
            ny = max(-1.0, min(1.0, dy * 0.46))
            raw.append(int(round(128.0 + nx * 127.0)))
            raw.append(int(round(128.0 + ny * 127.0)))
    return bytes(raw)


def bake_caustics() -> bytes:
    """Seamless caustic network built from wrapping periodic wave fields."""
    raw = bytearray()
    for py in range(SIZE):
        v = TAU * py / SIZE
        for px in range(SIZE):
            u = TAU * px / SIZE
            a = (
                math.sin(3.0 * u + 2.0 * v + 0.6)
                + 0.58 * math.sin(-2.0 * u + 4.0 * v + 1.7)
                + 0.36 * math.sin(5.0 * u - 3.0 * v + 3.1)
            )
            b = (
                math.sin(4.0 * u - 5.0 * v + 2.4)
                + 0.47 * math.sin(-6.0 * u - 3.0 * v + 0.8)
                + 0.30 * math.sin(7.0 * u + 4.0 * v + 5.0)
            )
            # Thin bright ridges where either wave field crosses zero.
            ridge_a = 1.0 - smoothstep(0.0, 0.62, abs(a))
            ridge_b = 1.0 - smoothstep(0.0, 0.70, abs(b))
            network = clamp01(0.62 * ridge_a * ridge_a + 0.38 * ridge_b * ridge_b)
            shimmer = 0.5 + 0.5 * math.sin(6.0 * u + 2.0 * v + 1.3) * math.sin(-3.0 * u + 7.0 * v)
            value = clamp01(0.12 + 0.76 * network + 0.12 * shimmer * (0.35 + 0.65 * network))
            raw.append(int(round(value * 255.0)))
    return bytes(raw)


def bake_clouds() -> bytes:
    """Soft tileable cloud mask from wrapped multi-octave value noise."""
    octaves = (
        (4, 0.50, 11),
        (8, 0.27, 29),
        (16, 0.15, 47),
        (32, 0.08, 73),
    )
    raw = bytearray()
    for py in range(SIZE):
        for px in range(SIZE):
            total = 0.0
            for period, amp, seed in octaves:
                total += amp * tile_value_noise(px, py, period, seed)
            # Soft cloud coverage: keep plenty of clear sky and a gentle bright core.
            cloud = smoothstep(0.34, 0.78, total)
            raw.append(int(round(cloud * 255.0)))
    return bytes(raw)


def main() -> int:
    out_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent / "android/app/src/main/assets"
    out_dir.mkdir(parents=True, exist_ok=True)
    assets: list[tuple[str, bytes, int]] = [
        ("water_normal.raw", bake_water_normal(), SIZE * SIZE * 2),
        ("caustics.raw", bake_caustics(), SIZE * SIZE),
        ("clouds.raw", bake_clouds(), SIZE * SIZE),
    ]
    for name, data, expected in assets:
        if len(data) != expected:
            raise SystemExit(f"{name}: expected {expected} bytes, got {len(data)}")
        (out_dir / name).write_bytes(data)
        print(f"wrote {out_dir / name} ({len(data)} bytes)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
