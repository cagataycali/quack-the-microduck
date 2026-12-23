import pytest
from fake import Fake


@pytest.fixture
def fake():
    dashboard = Fake()
    dashboard.start()
    yield dashboard
    dashboard.stop()
