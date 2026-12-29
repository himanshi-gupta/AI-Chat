import asyncio
import unittest
from dataclasses import replace
from unittest.mock import patch, AsyncMock

from httpx import AsyncClient, ASGITransport
from app import main


class BridgeTest(unittest.IsolatedAsyncioTestCase):
    async def test_round_trip(self):
        settings = replace(main.settings, agora_app_id="a"*32, agora_app_certificate="b"*32,
                           public_base_url="https://example.com")
        key = "test-only-" * 4
        with patch.object(main, "settings", settings), patch.object(main, "key", key), \
                patch.object(main.AgoraClient, "join_agent", AsyncMock(return_value={"agent_id": "123"})), \
                patch.object(main.AgoraClient, "leave_agent", AsyncMock()):
            async with main.lifespan(main.app), AsyncClient(
                    transport=ASGITransport(app=main.app), base_url="https://example.com") as api:
                start = "/start?local=2026-12-29T09:00:00"
                auth = {"Authorization": "Bearer " + key}
                self.assertEqual((await api.post(start)).status_code, 401)
                session = (await api.post(start, headers=auth)).json()
                channel = "/" + session["channel"]
                self.assertTrue(session["token"])
                self.assertEqual((await api.post(start, headers=auth)).status_code, 409)
                tools = main.current.tools()
                self.assertEqual(len(tools), 4)
                main.client._build_agent("test", tools)
                route = "/tools/createTask"
                call = {"id": "one", "args": {"title": "Pay rent", "due": ""}}
                self.assertEqual((await api.post(route, json=call)).status_code, 403)
                headers = {"X-Tool-Key": main.current.secret}
                request = asyncio.create_task(api.post(route, json=call, headers=headers))
                item = (await api.post(channel + "/poll", headers=auth)).json()
                self.assertEqual(item["args"], call["args"])
                self.assertLessEqual(item["budget"], 50000)
                result = {"error": "Declined"}
                await api.post(channel + "/result", headers=auth, json={"id": "one", "result": result})
                self.assertEqual((await request).json(), result)
                self.assertEqual((await api.post(route, json=call, headers=headers)).json(), result)
                self.assertTrue(main.current.queue.empty())
                await api.post(channel + "/end", headers=auth)
                self.assertEqual((await api.post(channel + "/poll", headers=auth)).status_code, 410)

    async def test_timeout(self):
        future = asyncio.get_running_loop().create_future()
        main.expire(future)
        self.assertIn("error", future.result())
