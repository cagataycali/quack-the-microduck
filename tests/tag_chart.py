"""A front-on 480 x 360 test chart generated independently of the lane estimator."""

import cv2
import numpy as np

CAMERA = dict(
    width=960,
    height=720,
    intrinsics=dict(calibrated=True, fx=960, fy=960, cx=480, cy=360, distortion=[0] * 5),
)


def chart(sign=198, near_left=194, shift=0):
    family = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_APRILTAG_36h11)
    image = np.full((360, 480), 245, np.uint8)
    for key, x, y in [
        (near_left, 164, 283),
        (195, 316, 283),
        (196, 164, 77),
        (197, 316 + shift, 77),
        (sign, 60, 153),
    ]:
        if key is not None:
            image[y - 32 : y + 32, x - 32 : x + 32] = cv2.aruco.generateImageMarker(family, key, 64)
    return cv2.imencode(".jpg", image)[1].tobytes()
