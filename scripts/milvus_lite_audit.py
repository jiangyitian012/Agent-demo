"""仅为隔离验收提供 REST 到 Milvus Lite 的适配，不访问已有向量服务。

在独立 Python 环境安装 milvus-lite==3.2.2。将随机测试令牌写入受限目录的
local-vector.secret，按同一令牌配置测试租户向量服务。命令示例
python scripts/milvus_lite_audit.py .run/isolated/vector-review
仅在受信任的工作站使用。关闭进程不会删除索引。
"""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import json
import hmac
import re
import sys

from milvus_lite.db import MilvusLite
from milvus_lite.schema.types import CollectionSchema, DataType, FieldSchema


class VectorApi(BaseHTTPRequestHandler):
    """仅允许知识索引使用的字段和查询，不透传任意地址或表达式。"""

    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        """不记录请求头与向量内容。"""

    def do_POST(self):
        if not hmac.compare_digest(self.headers.get("Authorization", ""), expected):
            self.send_error(401)
            return
        try:
            size = int(self.headers['Content-Length'])
            if not 0 < size <= 4 * 1024 * 1024:
                raise ValueError('请求超限')
            body = json.loads(self.rfile.read(size))
            data = self.execute(body)
            result = json.dumps(dict(code=0, data=data)).encode()
            self.send_response(200)
            print(self.path, 'OK', flush=True)
        except Exception as error:
            print(self.path, type(error).__name__, flush=True)
            result = b'{"code":1000,"message":"invalid audit request"}'
            self.send_response(400)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(result)))
        self.end_headers()
        self.wfile.write(result)

    def execute(self, body):
        """只读写本进程独占目录，索引、落盘、精确回查和余弦排序由 Milvus Lite 完成。"""
        if not self.path.startswith('/v2/vectordb/'):
            raise ValueError('未知入口')
        op = self.path.removeprefix('/v2/vectordb/')
        if op == 'collections/list':
            return store.list_collections()
        name = body['collectionName']
        if not re.fullmatch(r'aic4j_kb_\d+_m_\d+', name):
            raise ValueError('仅支持本次验收表')
        if op == 'collections/has':
            return dict(has=store.has_collection(name))
        if op == 'collections/create':
            if body['metricType'] != 'COSINE' or body['dimension'] != 1024 or body['autoID']:
                raise ValueError('索引参数无效')
            schema = CollectionSchema([
                FieldSchema('id', DataType.INT64, is_primary=True),
                FieldSchema('versionId', DataType.INT64),
                FieldSchema('vector', DataType.FLOAT_VECTOR, dim=1024)])
            table = store.create_collection(name, schema)
            table.create_index('vector', {'index_type': 'FLAT', 'metric_type': 'COSINE'})
            table.load()
            return {}
        if op == 'collections/drop' and re.fullmatch(r'aic4j_kb_3\d{9}_m_\d+', name):
            store.drop_collection(name)
            return {}
        table = store.get_collection(name)
        if op == 'entities/upsert':
            return dict(upsertCount=len(table.upsert(body['data'])))
        if op == 'entities/get':
            return table.get(body['id'], output_fields=['id', 'versionId'])
        if op == 'entities/delete' and re.fullmatch(r'id in \[[\d, ]+\]', body.get('filter', '')):
            return dict(deleteCount=table.delete(json.loads(body['filter'][6:])))
        if op == 'entities/search' and re.fullmatch(r'versionId in \[[\d, ]+\]', body.get('filter', '')):
            rows = table.search(body['data'], top_k=body['limit'], expr=body['filter'],
                                output_fields=['id', 'versionId'], anns_field='vector')[0]
            return [dict(id=row['id'], distance=row['distance'], versionId=row['entity']['versionId']) for row in rows]
        raise ValueError('验收未定义该操作')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit('需要指定本项目 .run 下的隔离索引目录')
    folder = Path(sys.argv[1]).resolve()
    if folder.name != 'vector-review' or not folder.is_relative_to(Path(__file__).resolve().parents[1] / '.run'):
        raise SystemExit('只允许使用 .run 下独立的 vector-review 目录')
    secret = (folder.parent / 'local-vector.secret').read_text(encoding='utf8').strip()
    if not secret.isascii() or len(secret) < 32 or any(char.isspace() for char in secret):
        raise SystemExit('测试令牌需要至少 32 个不包含空白的 ASCII 字符')
    expected = 'Bearer ' + secret
    with MilvusLite(str(folder)) as store, ThreadingHTTPServer(('127.0.0.1', 19547), VectorApi) as server:
        for collection in store.list_collections():
            store.get_collection(collection).load()
        server.serve_forever()
