import secrets

from fastapi import Depends, FastAPI, Header, HTTPException

import config
from system import get_stats

app = FastAPI(title="Chomelo")


def require_key(x_api_key: str = Header(default="")):
    if not config.API_KEY:
        raise HTTPException(503, "API_KEY no configurada")
    if not secrets.compare_digest(x_api_key.encode(), config.API_KEY.encode()):
        raise HTTPException(401, "Clave inválida")


@app.get("/")
def home():
    return {"status": "online"}


@app.get("/status", dependencies=[Depends(require_key)])
def status():
    return get_stats()
