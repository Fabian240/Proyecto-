import os
import sys
import tempfile
from datetime import timedelta
from pathlib import Path

os.environ.update(
    SSH_ACCOUNTS="0",
    HTTP_PORT="80",
    TLS_PORT="443",
    MAX_CONNECTIONS="1",
    TOKEN="1:FAKE",
    ADMIN_ID="111",
    API_KEY="clave",
    PUBLIC_IP="203.0.113.1",
    DB_PATH=str(Path(tempfile.mkdtemp()) / "test.db"),
)
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import pytest

import db


def in_days(days):
    return db.now() + timedelta(days=days)


@pytest.fixture(autouse=True)
def clean_db():
    with db.conn:
        for table in ("users", "traffic", "meter", "events"):
            db.conn.execute(f"DELETE FROM {table}")
