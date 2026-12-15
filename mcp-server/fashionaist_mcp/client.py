"""Thin client for the FashionAIst REST API, used by the MCP tools.

The MCP server is just another API client: it logs in as a real FashionAIst user and every call
goes through Spring's normal authentication, ownership and tenant checks. It holds no data and
has no privileges a browser user doesn't have.
"""

from __future__ import annotations

import copy
from typing import Any

import httpx
from mcp.server.mcpserver.exceptions import ToolError


class ApiError(ToolError):
    """An API failure with a message that is safe and useful to show to the model and user.

    Subclassing ToolError tells the MCP SDK the message is deliberate, so the model sees it
    (an unexpected exception is masked as a generic "Error executing tool")."""


class FashionAIstClient:
    def __init__(self, base_url: str, email: str | None = None, password: str | None = None,
                 token: str | None = None, transport: httpx.BaseTransport | None = None, timeout: float = 100.0) -> None:
        self._http = httpx.Client(base_url=base_url.rstrip("/"), timeout=timeout, transport=transport)
        self._email = email
        self._password = password
        self._token = token

    # --- plumbing --------------------------------------------------------------------------

    def _login(self) -> None:
        if not (self._email and self._password):
            raise ApiError("Not signed in. Set FASHIONAIST_EMAIL and FASHIONAIST_PASSWORD (or FASHIONAIST_TOKEN).")
        res = self._http.post("/api/v1/auth/login", json={"email": self._email, "password": self._password})
        if res.status_code != 200:
            raise ApiError("FashionAIst login failed: check FASHIONAIST_EMAIL and FASHIONAIST_PASSWORD.")
        self._token = res.json()["accessToken"]

    def request(self, method: str, path: str, *, json: Any = None, params: dict | None = None,
                headers: dict | None = None) -> httpx.Response:
        if self._token is None:
            self._login()
        for attempt in (1, 2):
            h = {"Authorization": f"Bearer {self._token}", **(headers or {})}
            try:
                res = self._http.request(method, path, json=json, params=_clean(params), headers=h)
            except httpx.HTTPError as e:
                raise ApiError(f"Cannot reach the FashionAIst API: {e}") from e
            if res.status_code == 401 and attempt == 1 and self._email:
                self._login()  # token expired: sign in again once
                continue
            if res.status_code >= 400:
                raise ApiError(_problem(res))
            return res
        raise ApiError("Not authorised.")

    def get(self, path: str, **params: Any) -> Any:
        return self.request("GET", path, params=params).json()

    def post(self, path: str, body: Any = None, headers: dict | None = None) -> Any:
        res = self.request("POST", path, json=body, headers=headers)
        return res.json() if res.content else None

    # --- domain helpers --------------------------------------------------------------------

    def update_design(self, design_id: str, changes: list[dict], name: str | None = None,
                      tags: list[str] | None = None) -> dict:
        """Read-modify-write with the optimistic lock: If-Match carries the version we read."""
        current = self.get(f"/api/v1/designs/{design_id}")
        spec = apply_patches(current["spec"], changes)
        body = {"name": name or current["name"], "spec": spec, "tags": tags if tags is not None else current["tags"]}
        res = self.request("PUT", f"/api/v1/designs/{design_id}", json=body,
                           headers={"If-Match": f'"{current["version"]}"'})
        return res.json()


def apply_patches(spec: dict, patches: list[dict]) -> dict:
    """Applies stylist-style patches ({"path": "palette.accent", "value": "#C0C0C0"}) to a spec copy."""
    out = copy.deepcopy(spec)
    for p in patches:
        path = p.get("path")
        if not isinstance(path, str) or not path:
            raise ApiError(f"Invalid change {p!r}: needs a 'path' such as 'fabric' or 'palette.accent'.")
        keys = path.split(".")
        node = out
        for k in keys[:-1]:
            if not isinstance(node.get(k), dict):
                node[k] = {}
            node = node[k]
        node[keys[-1]] = p.get("value")
    return out


def _clean(params: dict | None) -> dict | None:
    if params is None:
        return None
    return {k: v for k, v in params.items() if v is not None and v != ""}


def _problem(res: httpx.Response) -> str:
    try:
        body = res.json()
        detail = body.get("detail") or body.get("title") or body.get("error")
    except ValueError:
        detail = None
    return f"FashionAIst API error {res.status_code}: {detail or res.reason_phrase}"
