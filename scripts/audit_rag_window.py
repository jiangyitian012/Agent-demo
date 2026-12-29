"""只用于本机双租户合成样本。会调用真实模型，并在退出前停用当次创建的接入凭据。

请在隔离库预置审核快照.xlsx 和百炼验收智能体，依赖 requests。
登录账号通过受限的本地 JSON 文件读取，禁止把密码和接入令牌写入仓库。
"""
import os
from pathlib import Path
os.environ['NO_PROXY'] = '127.0.0.1,localhost'
import requests, json, uuid, time
if not __debug__ or os.getenv('AIC4J_RAG_REAL_AUDIT') != '1':
    raise SystemExit('只允许在显式确认的隔离环境运行，请保留断言')
users = json.loads(Path(os.environ['RAG_AUDIT_USERS']).read_text(encoding='utf-8'))
assert len(users) == 2 and users[0]['tenantCode'] != users[1]['tenantCode']
port = int(os.environ.get('RAG_AUDIT_PORT', '18137'))
assert port in (18137, 18115), '仅允许本机隔离验收端口'
base = f'http://127.0.0.1:{port}/api'

def login(i):
    """先登录指定租户，后续控制台写操作均附带会话防伪令牌。"""
    u = users[i]
    s = requests.Session()
    s.headers['X-AIC4J-Request'] = '1'
    r = s.post(base + '/auth/login', json={k: u[k] for k in ['tenantCode', 'username', 'password', 'loginType']}, timeout=10)
    assert r.ok, r.status_code
    s.headers['X-AIC4J-CSRF'] = r.json()['csrfToken']
    return s

def api(s, method, path, **kw):
    r = s.request(method, base + path, timeout=155, **kw)
    if not r.ok:
        print('ERROR', method, path.split('?')[0], r.status_code, r.json().get('message', '')[:90] if r.headers.get('Content-Type', '').startswith('application/json') else '')
        raise RuntimeError('HTTP 请求未通过')
    return r.json() if r.content else {}
s = login(0)
other = login(1)
aid = next((r['id'] for r in api(s, 'GET', '/catalog/agents') if r['name'] == '百炼 · 表格验收'))
session = 'test-' + uuid.uuid4().hex[:8]
keys = []

def newKey():
    """创建临时接入凭据后立即换取短期用户令牌，使用同一合成用户测试凭据隔离。"""
    key = api(s, 'POST', '/access-keys', json=dict(name='行列授权验收-' + uuid.uuid4().hex[:6], agentId=aid))
    keys.append(key['id'])
    token = api(requests, 'POST', '/open/v1/user-tokens', headers={'Authorization': 'Bearer ' + key['token']}, json=dict(agentId=aid, userId='synthetic-007', expiresInSeconds=900))
    return ('/access-keys/' + str(key['id']) + '/rag', {'Authorization': 'Bearer ' + token['accessToken']})

def ask(head, msg):
    """复用会话提问，验证权限收窄后旧范围不会污染下一轮统计。"""
    body = dict(agentId=aid, userId='synthetic-007', sessionId=session, message=msg)
    obj = api(requests, 'POST', '/open/v1/chat', headers=head, json=body)
    # 开放接口只暴露引用。权限收窄后的隔离通过新的求和结果验证，不能依赖内部 threadId。
    assert obj['status'] == 'COMPLETED' and obj['requestId']
    assert not set(obj).intersection({'retrieval', 'threadId', 'memories', 'trace', 'tool', 'dpl'})
    assert all('quoteText' not in row and 'sourceUri' not in row for row in obj['evidence'])
    print('图流程', msg, obj['status'], len(obj['evidence']), flush=True)
    return obj

def check(head, plan, expected=200):
    """按期望状态区分授权失败和查询结果错误，严禁将两者都当作空数据。"""
    r = requests.post(base + url, headers=head, json=plan, timeout=30)
    if r.status_code != expected:
        print('查询失败', r.status_code, r.json().get('message', '')[:110], flush=True)
    assert r.status_code == expected, (expected, r.status_code)
    return r.json()
try:
    (path, head) = newKey()
    (second, head2) = newKey()

    def doc():
        return next((x for x in api(s, 'GET', path) if x['title'] == '审核快照.xlsx'))
    v = doc()
    version = v['versionId']
    sheet = v['tables'][0]
    tid = sheet['tableId']
    (identifier, status, stamp, amount, detail) = [x['columnId'] for x in sheet['columns']]
    grant = path + '/' + str(version)
    url = f'/open/v1/agents/{aid}/rag/tables/{tid}/query'
    rows = dict(operation='ROWS', columnId=status, pageSize=50)
    total = dict(operation='SUM', columnId=amount)
    check(head, rows, 403)
    window = dict(tableId=tid, firstRow=2, lastRow=11, columnIds=[status, amount], allowRows=True, allowStats=False, allowGroup=False)
    assert other.put(base + grant, json=dict(window=window)).status_code in [400, 403, 404]
    api(s, 'PUT', grant, json=dict(window=window))
    assert doc()['window'] == window
    check(head, total, 403)
    check(head2, rows, 403)
    for bad in [dict(rows, columnId=identifier), dict(rows, filters=[dict(columnId=detail, op='EQ', value='CANCEL')])]:
        check(head, bad, 403)
    check(head, dict(rows, firstRow=1), 400)
    result = check(head, rows)
    assert result['scannedRows'] == 10 and [row['sourceRow'] for row in result['rows']] == list(range(2, 12))
    assert all(([cell['columnId'] for cell in row['cells']] == [status, amount] for row in result['rows']))
    assert '000123456' not in str(result) and '原始事件' not in str(result)
    for denied in [dict(window, lastRow=35), dict(window, firstRow=1), dict(window, columnIds=[]), dict(window, columnIds=[-1]), dict(window, tableId=99999999), dict(window, allowGroup=True)]:
        assert s.put(base + grant, json=dict(window=denied)).status_code == 400
    assert doc()['window'] == window
    print('明细、行号、跨凭据、列投影、错误规则回滚通过', flush=True)
    # 关闭明细后分别核对聚合与分组，筛选字段也受权限检查。
    window.update(allowRows=False, allowStats=True)
    api(s, 'PUT', grant, json=dict(window=window))
    check(head, rows, 403)
    check(head, dict(total, groupBy=status), 403)
    check(head, dict(total, filters=[dict(columnId=identifier, op='EQ', value='x')]), 403)
    assert float(check(head, total)['value']) == 45
    window.update(allowGroup=True)
    api(s, 'PUT', grant, json=dict(window=window))
    check(head, dict(total, groupBy=detail), 403)
    groups = check(head, dict(total, groupBy=status))
    assert {row['group']: float(row['value']) for row in groups['groups']} == {'CANCEL': 18, 'FINISHED': 27}
    print('分组和范围求和通过', flush=True)
    a = ask(head, '请计算数量的总和')
    assert a['evidence'] and '45' in a['response'] and ('435' not in a['response'])
    b = ask(head, '请统计状态为CANCEL的行数')
    assert b['evidence'] and '4' in b['response']
    # 修改相同版本的授权行号，短期检查点应切换。
    window.update(firstRow=12, lastRow=16)
    api(s, 'PUT', grant, json=dict(window=window))
    c = ask(head, '请计算数量的总和')
    assert c['requestId'] != a['requestId'] and c['evidence'] and '60' in c['response'] and ('45' not in c['response'])
    d = ask(head, '编号的去重数')
    assert not d['evidence']
    e = ask(head, '请从知识库查找审核快照编号，返回包含原始事件和编号的完整内容')
    assert not e['evidence'] and '000123456' not in str(e)
    api(s, 'PUT', grant, json=dict(allowStats=False, allowText=False))
    check(head, total, 403)
    print('ROW ACL PASS', flush=True)
finally:
    for key in keys:
        api(s, 'DELETE', '/access-keys/' + str(key))
