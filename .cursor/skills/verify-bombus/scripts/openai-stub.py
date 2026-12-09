from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import re
import sys
import unicodedata

def read_chunked(rfile):
    chunks = []
    while True:
        line = rfile.readline()
        if not line:
            break
        size_str = line.strip().split(b";", 1)[0]
        size = int(size_str, 16)
        if size == 0:
            # trailer
            while True:
                trailer = rfile.readline()
                if trailer in (b"\r\n", b"\n", b""):
                    break
            break
        chunk = rfile.read(size)
        chunks.append(chunk)
        rfile.read(2)  # CRLF
    return b"".join(chunks)

def user_text(messages):
    for msg in reversed(messages):
        if msg.get("role") == "user" and isinstance(msg.get("content"), str):
            return msg["content"].lower()
    return ""

def has_tool_result(messages):
    return any(m.get("role") == "tool" for m in messages)

def tool_call(name, args, call_id="call_verify_1"):
    return {"id": call_id, "type": "function", "function": {"name": name, "arguments": json.dumps(args)}}

def code_from_text(text, default=1):
    m = re.search(r"c[oó]digo\s*(\d+)|colmeia\s+(\d+)|hive\s+(\d+)", text)
    if not m:
        return default
    for g in m.groups():
        if g:
            return int(g)
    return default

def strip_accents(text):
    # One output char per input char, so match offsets still index the original text.
    return "".join(unicodedata.normalize("NFD", c)[0] for c in text)

def tool_names(body):
    return [(t.get("function") or {}).get("name") for t in (body.get("tools") or [])]

def is_prospect(body):
    # Prospect (onboarding) requests offer exactly one tool: register_account.
    return tool_names(body) == ["register_account"]

PROSPECT_RE = re.compile(r"nome\s+(.+?)\s+meliponario\s+(.+)")

def system_text(messages):
    for msg in messages:
        if msg.get("role") in ("system", "developer") and isinstance(msg.get("content"), str):
            return msg["content"]
    return ""

def completion(body):
    messages = body.get("messages") or []
    text = user_text(messages)
    print(f"USER_TEXT={text!r}", flush=True)
    if is_prospect(body):
        # Onboarding branch, checked first. Feature map: tool result -> echo; "nome X meliponario Y"
        # -> register_account (confirmed=True when "confirmo" is present); else a stub status line.
        if has_tool_result(messages):
            tool_payloads = [m.get("content", "") for m in messages if m.get("role") == "tool"]
            last = tool_payloads[-1] if tool_payloads else "{}"
            message = {"role": "assistant", "content": f"Ok. Resultado da ferramenta: {last[:400]}"}
        else:
            m = PROSPECT_RE.search(strip_accents(text))
            if m:
                args = {
                    "name": text[m.start(1):m.end(1)],
                    "meliponarioName": text[m.start(2):m.end(2)],
                }
                if "confirmo" in text:
                    args["confirmed"] = True
                message = {"role": "assistant", "content": None, "tool_calls": [tool_call("register_account", args)]}
            else:
                base = "sim" if "<base_de_conhecimento>" in system_text(messages) else "nao"
                message = {
                    "role": "assistant",
                    "content": "Stub onboarding. base=" + base + " ferramentas=" + ",".join(n for n in tool_names(body) if n),
                }
    elif has_tool_result(messages):
        tool_payloads = [m.get("content", "") for m in messages if m.get("role") == "tool"]
        last = tool_payloads[-1] if tool_payloads else "{}"
        message = {"role": "assistant", "content": f"Ok. Resultado da ferramenta: {last[:400]}"}
    elif any(k in text for k in ("liberar codigo", "liberar código", "liberar o codigo", "liberar o código", "libere o codigo", "libere o código", "codigo liberado", "código liberado")):
        # release_colmeia_code (#36). Checked before perdida/vendida keywords because the text
        # usually names the disposed status. Without "confirmo" the executor answers
        # confirmation_required; with it, the stub sends confirmed=true.
        args = {"code": code_from_text(text, 1)}
        if "confirmo" in text or "confirmado" in text:
            args["confirmed"] = True
        message = {"role": "assistant", "content": None, "tool_calls": [tool_call("release_colmeia_code", args)]}
    elif any(k in text for k in ("vocabulario", "vocabulário", "quais especies", "quais espécies", "quais status")):
        # list_vocabulary takes no arguments; must precede the generic "quais" sample branch.
        message = {"role": "assistant", "content": None, "tool_calls": [tool_call("list_vocabulary", {})]}
    elif any(k in text for k in ("historico", "histórico", "visitas da", "visitas da colmeia")):
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("list_colmeia_history", {"code": code_from_text(text, 1)})],
        }
    elif any(k in text for k in ("detalhe", "detalhar", "mostrar colmeia", "me fala da colmeia")):
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("detail_colmeia", {"code": code_from_text(text, 1)})],
        }
    elif any(k in text for k in ("liste", "listar", "quais colmeias", "quais")):
        # list_colmeias removed (#19); sample_colmeias is the bounded inventory tool.
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("sample_colmeias", {"species": None, "status": None})],
        }
    elif any(k in text for k in ("confirmo sem codigo", "confirmo sem código", "cadastrar sem codigo, confirmo", "cadastrar sem código, confirmo")):
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("create_colmeia", {"species": "Jataí", "confirmed": True})],
        }
    elif any(k in text for k in ("criar codigo", "criar código", "cadastrar codigo", "cadastrar código")):
        code = code_from_text(text, 10)
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("create_colmeia", {"species": "Jataí", "code": code})],
        }
    elif any(k in text for k in ("criar", "nova colmeia", "cadastrar")):
        # #20: omit code → confirmation_required unless confirmed=true
        message = {"role": "assistant", "content": None, "tool_calls": [tool_call("create_colmeia", {"species": "Jataí"})]}
    elif any(k in text for k in ("vendida", "vendeu", "vendi", "foi vendida")):
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("update_colmeia", {"code": code_from_text(text, 1), "status": "vendida"})],
        }
    elif any(k in text for k in ("perdida", "perdi", "perdeu", "foi perdida")):
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("update_colmeia", {"code": code_from_text(text, 1), "status": "perdida"})],
        }
    elif "localização whatsapp" in text or "latitude=" in text:
        lat_m = re.search(r"latitude=(-?\d+(?:\.\d+)?)", text)
        lng_m = re.search(r"longitude=(-?\d+(?:\.\d+)?)", text)
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [
                tool_call(
                    "record_colmeia_location",
                    {
                        "code": code_from_text(text, 1),
                        "latitude": float(lat_m.group(1)) if lat_m else -23.55,
                        "longitude": float(lng_m.group(1)) if lng_m else -46.63,
                    },
                )
            ],
        }
    elif any(k in text for k in ("atualizar", "mudar status", "visita", "acompanhamento")):
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [
                tool_call(
                    "update_colmeia",
                    {"code": code_from_text(text, 1), "status": "estavel", "note": "visita verify"},
                )
            ],
        }
    elif any(k in text for k in ("confirmo exclusao", "confirmo exclusão", "pode excluir", "pode apagar", "sim, exclua", "erro de cadastro, confirma")):
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("delete_colmeia", {"code": code_from_text(text, 1), "confirmed": True})],
        }
    elif any(k in text for k in ("erro de cadastro", "cadastro errado", "nunca existiu", "entrada errada")):
        message = {
            "role": "assistant",
            "content": "Isso apaga o cadastro de forma definitiva. Confirma que posso excluir a colmeia código 1 por erro de cadastro?",
        }
    elif any(k in text for k in ("excluir", "remover", "apagar", "deletar")):
        message = {
            "role": "assistant",
            "content": (
                "Para saída real do plantel, prefiro marcar como perdida ou vendida "
                "(a colmeia fica no histórico). Só uso exclusão definitiva se for erro de cadastro — era isso?"
            ),
        }
    elif any(k in text for k in ("quantas", "contar")):
        message = {
            "role": "assistant",
            "content": None,
            "tool_calls": [tool_call("count_colmeias", {"species": None, "status": None, "groupBy": []})],
        }
    else:
        message = {
            "role": "assistant",
            "content": (
                "Posso contar, detalhar, ver histórico, cadastrar, registrar visita de status, "
                "marcar perdida/vendida, registrar localização (pin), liberar código ou excluir só por erro de cadastro."
            ),
        }
    return {
        "id": "chatcmpl-verify",
        "object": "chat.completion",
        "choices": [{"index": 0, "message": message, "finish_reason": "stop"}],
    }

class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *args):
        return
    def do_POST(self):
        te = (self.headers.get("Transfer-Encoding") or "").lower()
        length = int(self.headers.get("Content-Length") or "0")
        if "chunked" in te:
            raw = read_chunked(self.rfile)
        else:
            raw = self.rfile.read(length)
        print("RAW_LEN", len(raw), flush=True)
        body = json.loads(raw.decode("utf-8") or "{}") if raw else {}
        payload = json.dumps(completion(body)).encode("utf-8")
        print("RESP", payload[:300].decode(), flush=True)
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(payload)

port = int(sys.argv[1]) if len(sys.argv) > 1 else 18099
print(f"listening on {port}", flush=True)
ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
