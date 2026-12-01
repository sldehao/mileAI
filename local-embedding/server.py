"""Loopback-only OpenAI-compatible endpoint backed by a real local ONNX model."""
import json
import os
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
os.environ.setdefault('HF_HOME', str(ROOT / '.cache-embedding' / 'huggingface'))
os.environ.setdefault('HF_HUB_DISABLE_TELEMETRY', '1')
from fastembed import TextEmbedding
from tokenizers import Tokenizer

MODEL = 'BAAI/bge-small-zh-v1.5'
DIMENSIONS = 512

def validate_request(body, tokenizer):
    if body.get('model') != MODEL or body.get('dimensions', DIMENSIONS) != DIMENSIONS:
        raise ValueError('本地模型固定为 BAAI/bge-small-zh-v1.5，维度为 512')
    if body.get('encoding_format', 'float') != 'float':
        raise ValueError('仅支持 float 输出')
    texts = body.get('input')
    if isinstance(texts, str):
        texts = [texts]
    if not isinstance(texts, list) or not 1 <= len(texts) <= 16:
        raise ValueError('每批需要 1–16 条文本')
    if any(not isinstance(text, str) or not text.strip() for text in texts):
        raise ValueError('文本不能为空')
    if any(len(tokenizer.encode(text).ids) > 512 for text in texts):
        raise ValueError('输入超过 512 Token；请缩短问题或减小 FAQ_CHUNK_SIZE，服务不会静默截断')
    return texts


def main():
    local = ROOT / '.cache-embedding' / 'bge-small-zh-v1.5'
    options = {'specific_model_path': str(local)} if (local / 'model_optimized.onnx').exists() else {}
    model = TextEmbedding(model_name=MODEL, cache_dir=str(ROOT / '.cache-embedding'), threads=4, **options)
    tokenizer = Tokenizer.from_str(model.model.tokenizer.to_str())
    tokenizer.no_truncation()
    tokenizer.no_padding()

    class Handler(BaseHTTPRequestHandler):
        def send_json(self, status, body):
            data = json.dumps(body, ensure_ascii=False).encode('utf-8')
            self.send_response(status)
            self.send_header('Content-Type', 'application/json; charset=utf-8')
            self.send_header('Content-Length', str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            if self.path != '/health':
                self.send_json(404, {'error': 'not found'})
                return
            self.send_json(200, {'status': 'ready', 'model': MODEL, 'dimensions': DIMENSIONS})

        def do_POST(self):
            if self.path != '/v1/embeddings':
                self.send_json(404, {'error': 'not found'})
                return
            try:
                length = int(self.headers.get('Content-Length', '0'))
                if not 0 < length <= 256 * 1024:
                    raise ValueError('请求正文上限 256 KiB')
                body = json.loads(self.rfile.read(length))
                if not isinstance(body, dict):
                    raise ValueError('需要 JSON 对象')
                texts = validate_request(body, tokenizer)
            except (ValueError, TypeError) as error:
                self.send_json(400, {'error': {'type': 'invalid_request_error', 'message': str(error)}})
                return
            try:
                vectors = list(model.embed(texts, batch_size=16))
                self.send_json(200, {'object': 'list', 'model': MODEL,
                                    'data': [{'object': 'embedding', 'index': i, 'embedding': v.tolist()}
                                             for i, v in enumerate(vectors)]})
            except Exception:
                self.send_json(500, {'error': {'type': 'local_inference_error', 'message': '本地模型推理失败'}})

        def log_message(self, fmt, *args):
            # No documents, vectors or authorization headers are logged.
            pass

    server = HTTPServer(('127.0.0.1', 11435), Handler)
    server.timeout = 60
    print('Local embedding ready: http://127.0.0.1:11435/v1/embeddings', flush=True)
    server.serve_forever()

if __name__ == '__main__':
    main()
