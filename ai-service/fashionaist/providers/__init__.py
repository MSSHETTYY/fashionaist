from typing import Protocol

from fashionaist.schemas import AnalyseRequest, AnalyseResponse


class VisionProvider(Protocol):
    def analyse(self, request: AnalyseRequest) -> AnalyseResponse: ...


def get_vision_provider(name: str) -> VisionProvider:
    if name == "mock":
        from fashionaist.providers.mock import MockVisionProvider

        return MockVisionProvider()
    if name == "clip":
        raise NotImplementedError("FashionCLIP provider lands in week 6; install the [clip] extra")
    raise ValueError(f"Unknown vision provider: {name}")
