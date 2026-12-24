"""Stands in for decord, which has no Linux ARM wheel. The model's processor imports it, but only uses it for video."""


def _missing(*_, **__):
    raise NotImplementedError("This service reads pictures, not video")


VideoReader = VideoLoader = cpu = gpu = _missing
