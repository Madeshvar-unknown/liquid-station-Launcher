#!/usr/bin/env python3
"""Bake the station artwork's water/land signed distance field.

The artwork is 1080 x 2400. Only its detailed coastline band (y=1250..1506)
needs a texture. Farther up is land/sky and farther down is all water.
R8, 540 x 128, signed source-pixel distance mapped from [-24, 24] to [0, 255].
No image libraries are needed. Keep the polygons in original artwork pixels
so the mask can be adjusted if station_bg.png changes.
"""
import math
from pathlib import Path

WIDTH, HEIGHT = 540, 128
TOP = 1250
RANGE = 24.0
OUTPUT = Path(__file__).resolve().parents[1] / "rust-engine/src/water_mask.raw"

# Water in front of the island, platform wall, and train, continuing around
# the rightmost carriage all the way to the distant horizon.
FOREGROUND = (
    (0, 1401), (20, 1404), (32, 1412), (39, 1424), (52, 1430), (54, 1435),
    (76, 1439), (96, 1434), (128, 1432), (162, 1430), (196, 1430),
    (228, 1428), (253, 1425), (282, 1426), (310, 1430), (338, 1428),
    (363, 1421), (383, 1413), (408, 1399), (433, 1397), (452, 1397),
    (473, 1401), (492, 1410), (513, 1417), (543, 1417), (566, 1411),
    (587, 1405), (607, 1397), (630, 1388), (655, 1383), (680, 1379),
    (695, 1386), (722, 1387), (752, 1390), (781, 1389), (809, 1386),
    (836, 1377), (859, 1366), (882, 1356), (908, 1346),
    (932, 1336), (953, 1327), (969, 1323), (972, 1284),
    (1080, 1283), (1080, 2400), (0, 2400),
)

# The separate pocket of water behind the cherry-tree island, in front of
# the retaining wall. Follow the foliage so the grass itself stays rigid.
LEFT_COVE = (
    (0, 1337), (38, 1336), (76, 1337), (120, 1338), (169, 1340),
    (173, 1345), (182, 1361), (187, 1374), (179, 1367), (169, 1355),
    (164, 1347), (155, 1349), (149, 1357), (143, 1365), (136, 1371),
    (129, 1361), (119, 1353), (110, 1349), (100, 1350), (90, 1354), (83, 1361),
    (79, 1371), (73, 1379), (66, 1377), (55, 1383), (49, 1394),
    (39, 1397), (27, 1400), (20, 1404), (0, 1406),
)

# Distant sea seen between platform columns and railings. Keep the metal
# railings, posts, flowers and bench outside the mask.
REAR_OPENINGS = (
    ((445, 1288), (461, 1288), (461, 1305), (445, 1305)),
    ((470, 1289), (541, 1288), (541, 1306), (470, 1306)),
    ((548, 1289), (553, 1289), (553, 1305), (548, 1305)),
    ((575, 1284), (623, 1284), (623, 1299), (575, 1299)),
    ((631, 1284), (641, 1284), (641, 1300), (631, 1300)),
    ((659, 1284), (683, 1284), (683, 1304), (659, 1304)),
)

# Occluders in the water: the signal posts and their feet, loose blossom
# clusters above the cove, and a small projecting rock at its front edge.
OCCLUDERS = (
    ((979, 1250), (986, 1250), (986, 1301), (980, 1301)),
    ((1015, 1250), (1026, 1250), (1026, 1331), (1016, 1336)),
    ((1046, 1250), (1058, 1250), (1058, 1322), (1047, 1324)),
    ((1068, 1250), (1077, 1250), (1077, 1316), (1069, 1319)),
    ((44, 1333), (70, 1333), (69, 1343), (65, 1356), (58, 1355), (54, 1344)),
    ((54, 1430), (66, 1428), (82, 1435), (79, 1445), (56, 1444)),
)


def fill(mask, polygon, value):
    for row in range(HEIGHT):
        y = TOP + 2 * row + 1
        crossings = []
        for (x0, y0), (x1, y1) in zip(polygon, polygon[1:] + polygon[:1]):
            if (y0 > y) != (y1 > y):
                crossings.append(x0 + (y - y0) * (x1 - x0) / (y1 - y0))
        crossings.sort()
        for left, right in zip(crossings[::2], crossings[1::2]):
            first = max(0, math.ceil((left - 1) / 2))
            end = min(WIDTH, math.ceil((right - 1) / 2))
            for col in range(first, end):
                mask[row * WIDTH + col] = value


def bake():
    mask = bytearray(WIDTH * HEIGHT)
    for poly in (FOREGROUND, LEFT_COVE, *REAR_OPENINGS):
        fill(mask, poly, 1)
    for poly in OCCLUDERS:
        fill(mask, poly, 0)

    # Two-pass chamfer transform. A half-texel distance at the coastline
    # puts the bilinearly filtered zero crossing right between the classes.
    d = [RANGE] * len(mask)
    for y in range(HEIGHT):
        for x in range(WIDTH):
            i = y * WIDTH + x
            if ((x and mask[i-1] != mask[i]) or
                (x+1 < WIDTH and mask[i+1] != mask[i]) or
                (y and mask[i-WIDTH] != mask[i]) or
                (y+1 < HEIGHT and mask[i+WIDTH] != mask[i])):
                d[i] = 0.5
    diag = math.sqrt(2)
    for y in range(HEIGHT):
        for x in range(WIDTH):
            i = y * WIDTH + x
            if x:
                d[i] = min(d[i], d[i-1]+1)
            if y:
                d[i] = min(d[i], d[i-WIDTH]+1)
                if x:
                    d[i] = min(d[i], d[i-WIDTH-1]+diag)
                if x+1 < WIDTH:
                    d[i] = min(d[i], d[i-WIDTH+1]+diag)
    for y in reversed(range(HEIGHT)):
        for x in reversed(range(WIDTH)):
            i = y * WIDTH + x
            if x+1 < WIDTH:
                d[i] = min(d[i], d[i+1]+1)
            if y+1 < HEIGHT:
                d[i] = min(d[i], d[i+WIDTH]+1)
                if x:
                    d[i] = min(d[i], d[i+WIDTH-1]+diag)
                if x+1 < WIDTH:
                    d[i] = min(d[i], d[i+WIDTH+1]+diag)
    return bytes(round(127.5 * (1 + (1 if m else -1) * min(1, 2*v/RANGE)))
                 for m, v in zip(mask, d))


if __name__ == "__main__":
    OUTPUT.write_bytes(bake())
    print(f"{OUTPUT}: {WIDTH}x{HEIGHT}, {WIDTH*HEIGHT} bytes")
