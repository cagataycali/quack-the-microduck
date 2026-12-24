"""AprilTag 36h11 observations in dashboard JPEG coordinates. No motion commands."""

import contextlib

import cv2
import numpy as np

from .tags import TAGS

# One background analysis per duck. Leave CPUs free for video, audio and the control loop.
cv2.setNumThreads(1)

# The printed MicroDuck sock lane, in mm. X goes towards the basket, Y to the left.
# 198 stands on the basket, on a different plane.
FLOOR = {194: (33, 47.5), 195: (33, -47.5), 196: (162, 47.5), 197: (162, -47.5)}
CORNERS = np.array([[20, 20], [20, -20], [-20, -20], [-20, 20]], float)
BAR = np.array([[71, 22], [71, -22], [59, -22], [59, 22], [65, 0]], float)
DECK = np.concatenate([center + CORNERS for center in FLOOR.values()])
DICTIONARY = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_APRILTAG_36h11)
PARAMS = cv2.aruco.DetectorParameters()
# Finds more small tags than CORNER_REFINE_APRILTAG, in a quarter of the time, and without its shift of
# almost half a pixel to the right and down.
PARAMS.cornerRefinementMethod = cv2.aruco.CORNER_REFINE_SUBPIX
FINDER = cv2.aruco.ArucoDetector(DICTIONARY, PARAMS)
# How much the picture is enlarged first, and the surroundings of a tag that was there a moment ago.
WHOLE, CLOSE = 1.5, 3
# Pictures in a row for which a tag that is gone is looked for more closely.
PATIENCE = 6
# A tag's own corners in half tag sides: X to its right, Y to its top, Z out of its face.
FACE = np.array([[-1, 1, 0], [1, 1, 0], [1, -1, 0], [-1, -1, 0]], float)
# The arrows are as long as the tag's side, and on a small tag at least this many pixels.
ARROW = 44


def lens(camera, width, height):
    """Use only reported calibration for the same crop and orientation as the JPEG."""
    try:
        intr = camera["intrinsics"]
        if intr.get("calibrated") is not True or camera.get("rotate", 0) != 0:
            return None
        sx, sy = width / camera["width"], height / camera["height"]
        k = np.array(
            [[intr["fx"] * sx, 0, intr["cx"] * sx], [0, intr["fy"] * sy, intr["cy"] * sy], [0, 0, 1]], float
        )
        d = np.array(intr["distortion"], float)
        if (
            d.shape == (5,)
            and np.isfinite(d).all()
            and np.isfinite(k).all()
            and min(k[0, 0], k[1, 1]) > 0
            and abs(sx - sy) <= 0.01
        ):
            return k, d
    except (AttributeError, KeyError, TypeError, ValueError, ArithmeticError):
        pass
    return None


def project(points, matrix):
    return cv2.perspectiveTransform(points.reshape(-1, 1, 2), matrix).reshape(-1, 2)


def fit(uv, use):
    h, _ = cv2.findHomography(DECK[use], uv[use], method=0)
    if h is None or not np.isfinite(h).all() or np.linalg.cond(h) > 1e9:
        raise ValueError("Degenerate layout")
    return np.linalg.inv(h)


def lane(pixels, optics, size):
    """Check every corner, including prediction from the other three tags alone."""
    uv = pixels
    if optics:
        k, d = optics
        uv = cv2.undistortPoints(pixels, k, d, P=k).reshape(-1, 2)
    inv = fit(uv, slice(None))
    residual = np.linalg.norm(project(uv, inv) - DECK, axis=1).max()
    if not residual <= 2:
        return None
    errors = []
    for i in range(4):
        omit = np.arange(16) // 4 == i
        pred = project(uv[omit], fit(uv, ~omit))
        errors.extend(np.linalg.norm(pred - DECK[omit], axis=1))
    if not np.all(np.array(errors) <= 3):
        return None

    bar = project(BAR, np.linalg.inv(inv))
    position = None
    if optics:
        # Reapply distortion for drawing on the original frame. Check the rigid pose
        # separately before reporting an estimate in camera coordinates.
        rays = np.c_[bar, np.ones(len(bar))] @ np.linalg.inv(k).T
        bar = cv2.projectPoints(rays, np.zeros(3), np.zeros(3), k, d)[0].reshape(-1, 2)
        xyz = np.c_[DECK, np.zeros(len(DECK))]
        ok, r, t = cv2.solvePnP(xyz, pixels, k, d)
        if ok:
            rotation = cv2.Rodrigues(r)[0]
            camera = xyz @ rotation.T + t.ravel()
            check = cv2.projectPoints(xyz, r, t, k, None)[0].reshape(-1, 2)
            if (camera[:, 2] > 0).all() and np.linalg.norm(project(check, inv) - DECK, axis=1).max() <= 2:
                position = (rotation @ [65, 0, 0] + t.ravel()).round(1).tolist()
    outline = bar[:4].astype(np.float32)
    if (
        not ((bar >= 0) & (bar < size)).all()
        or not cv2.isContourConvex(outline)
        or cv2.contourArea(outline, oriented=True) <= 0
    ):
        return None
    return {
        "bar_px": bar[:4].round(2).tolist(),
        "center_px": bar[4].round(2).tolist(),
        "bar_camera_mm": position,
        "camera_matrix": optics[0].tolist() if optics else None,
        "distortion": optics[1].tolist() if optics else None,
        "fit_mm": round(float(residual), 2),
        "held_out_mm": round(float(max(errors)), 2),
        "image_to_lane": inv.tolist(),
    }


def find(gray, scale):
    """The tags in an enlarged picture, as (ID, corners) in the pixels of the original."""
    large = cv2.resize(gray, None, fx=scale, fy=scale, interpolation=cv2.INTER_CUBIC)
    corners, ids, _ = FINDER.detectMarkers(large)
    for key, points in zip(() if ids is None else ids.ravel(), corners):
        quad = (points.reshape(4, 2).astype(float) + 0.5) / scale - 0.5
        if np.isfinite(quad).all():
            yield int(key), quad


def closer(gray, key, quad):
    """Look for one tag again around the place where it was, in this picture."""
    reach = max(2 * np.ptp(quad, axis=0).max(), 60)
    limit = gray.shape[::-1]
    x0, y0 = np.clip(quad.mean(0) - reach, 0, limit).astype(int)
    x1, y1 = np.clip(quad.mean(0) + reach, 0, limit).astype(int)
    if min(x1 - x0, y1 - y0) < 20:
        return
    for other, found in find(gray[y0:y1, x0:x1], CLOSE):
        if other == key:
            yield key, found + [x0, y0]


def poses(quad, optics, past):
    """How the tag stands before the camera, as (rotation, place, misfit), the likelier answer first. A small
    flat square looks almost the same tilted either way, so both answers are followed from picture to
    picture, and the one that fitted better over time counts."""
    k, d = optics
    _, turns, places, errors = cv2.solvePnPGeneric(FACE, quad, k, d, flags=cv2.SOLVEPNP_IPPE_SQUARE)
    now = [(cv2.Rodrigues(r)[0], t.ravel(), float(e[0])) for r, t, e in zip(turns, places, errors)]
    if len(now) == 2 and past and len(past) == 2:

        def alike(a, b):
            return np.trace(now[a][0].T @ past[0][0]) + np.trace(now[b][0].T @ past[1][0])

        if alike(1, 0) > alike(0, 1):
            now.reverse()
        now = [(r, t, 0.8 * before[2] + 0.2 * e) for (r, t, e), before in zip(now, past)]
        # Change over only for a clearly better fit.
        if now[1][2] < 0.7 * now[0][2]:
            now.reverse()
    return now


def arrows(quad, center, optics, pose):
    """Where the tips of X, Y and Z are in the picture, or None when one is behind the camera or far away."""
    rotation, place, _ = pose
    k, d = optics
    side = np.linalg.norm(quad - np.roll(quad, 1, axis=0), axis=1).mean()
    tips = np.eye(3) * 2 * max(1, ARROW / side)
    if ((tips @ rotation.T + place)[:, 2] <= 0.1).any():
        return None
    spots = cv2.projectPoints(tips, rotation, place, k, d)[0].reshape(-1, 2)
    if not np.isfinite(spots).all() or np.abs(spots - center).max() > 8 * max(side, ARROW):
        return None
    return spots.round(2).tolist()


def detect(jpeg, camera, seen=None, thorough=False):
    """`seen` is what the caller keeps between the pictures of one camera: where each tag was last, and how it
    stood. The corners that come back are always measured in this picture. `thorough` takes four times as long and
    finds smaller tags, for a single picture that somebody asked for."""
    gray = cv2.imdecode(np.frombuffer(jpeg, np.uint8), cv2.IMREAD_GRAYSCALE)
    if gray is None:
        return None
    seen = {} if seen is None else seen
    height, width = gray.shape
    optics = lens(camera, width, height)
    quads = list(find(gray, WHOLE))
    if thorough:
        found = {key for key, _ in quads}
        quads.extend((key, quad) for key, quad in find(gray, CLOSE) if key not in found)
    for key in seen.keys() - {key for key, _ in quads}:
        seen[key]["missed"] += 1
        quads.extend(closer(gray, key, seen[key]["quad"]))
        if seen[key]["missed"] >= PATIENCE:
            del seen[key]
    tags = []
    floor = {}
    duplicate = False
    for key, quad in quads:
        # Intersect the diagonals. The mean of the corners drifts under perspective.
        a, b, c, d = np.c_[quad, np.ones(4)]
        center = np.cross(np.cross(a, c), np.cross(b, d))
        if abs(center[2]) < 1e-8:
            continue
        center = center[:2] / center[2]
        alone = sum(other == key for other, _ in quads) == 1
        known, pose, tips, away = TAGS.get(key), None, None, None
        if optics:
            # A tag without arrows is still a tag.
            with contextlib.suppress(cv2.error, np.linalg.LinAlgError, ValueError):
                pose = poses(quad, optics, alone and seen.get(key, {}).get("pose"))
                tips = arrows(quad, center, optics, pose[0]) if pose else None
                # The pose is in halves of the tag's side.
                if pose and known:
                    away = round(float(np.linalg.norm(pose[0][1])) * known.size_m / 2, 3)
        if alone:
            seen[key] = {"quad": quad, "pose": pose, "missed": 0}
        tags.append(
            {
                "id": key,
                "corners_px": quad.round(2).tolist(),
                "center_px": center.round(2).tolist(),
                "axes_px": tips,
                "name": known.name if known else None,
                "distance_m": away,
            }
        )
        if key in FLOOR:
            duplicate |= key in floor
            floor[key] = quad
    result = {
        "size": [width, height],
        "tags": sorted(tags, key=lambda tag: tag["id"]),
        "lens_corrected": optics is not None,
        "lane": None,
        "issue": "duplicate" if duplicate else "incomplete",
    }
    if not duplicate and len(floor) == len(FLOOR):
        result["issue"] = "layout"
        try:
            result["lane"] = lane(np.concatenate([floor[i] for i in FLOOR]), optics, [width, height])
        except (cv2.error, np.linalg.LinAlgError, ValueError):
            pass
        if result["lane"]:
            result["issue"] = None
    return result
