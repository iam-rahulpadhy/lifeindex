#!/usr/bin/env python3
"""Run against a freshly started synthetic-mode LifeIndex via its frontend proxy."""
import concurrent.futures
import json
import os
import time
import urllib.error
import urllib.request
import uuid

BASE = os.environ.get('LIFEINDEX_URL', 'http://localhost:3001').rstrip('/')


def request(path, method='GET', body=None, token=None, expected=(200,)):
    headers = {'Content-Type': 'application/json', 'Accept': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + '/api' + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=40) as res:
            status, raw = res.status, res.read()
    except urllib.error.HTTPError as err:
        status, raw = err.code, err.read()
    assert status in expected, f'{method} {path}: HTTP {status}, expected {expected}'
    return json.loads(raw) if raw else None


def register():
    name = 'smoke_' + uuid.uuid4().hex[:12]
    data = {'username': name, 'password': uuid.uuid4().hex, 'email': name + '@example.com', 'timezone': 'UTC'}
    return data, request('/auth/register', 'POST', data)['token']


def run():
    for _ in range(60):
        try:
            if request('/health')['status'] == 'ok':
                break
        except (OSError, AssertionError, ValueError):
            time.sleep(2)
    else:
        raise RuntimeError('Backend did not become healthy through the frontend proxy')
    with urllib.request.urlopen(BASE, timeout=10) as res:
        assert res.status == 200 and b'<html' in res.read().lower()
    assert request('/auth/features')['aiMode'] == 'synthetic', 'Run smoke test only in synthetic mode'
    request('/checkins/today', expected=(401,))
    data, token = register()
    _, other = register()
    try:
        assert request('/auth/login', 'POST', {'username': data['username'], 'password': data['password']})['token']
        assert request('/stock/summary', token=token)['currentPrice'] == 100
        plan = {'goals': [{'description': 'Complete a coding exercise'}]}
        draft = request('/checkins/today/plan', 'PUT', plan, token)
        assert draft['status'] == 'PLAN_DRAFT'
        committed = request('/checkins/today/plan/commit', 'POST', plan, token)
        assert committed['status'] == 'PLAN_COMMITTED'
        request('/checkins/today/plan', 'PUT', plan, token, (409,))
        request('/checkins/' + committed['id'], token=other, expected=(404,))
        reflection = {'completedGoalIds': [committed['goals'][0]['id']], 'journalText': 'I completed my fictional coding exercise.', 'restOrContext': False, 'contextNote': '', 'tags': 'coding'}
        wrong = dict(reflection, completedGoalIds=['not-my-goal'])
        request('/checkins/today/evening', 'PUT', wrong, token, (400,))
        saved = request('/checkins/today/evening', 'PUT', reflection, token)
        assert saved['goals'][0]['completed']
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            results = list(pool.map(lambda _: request('/checkins/today/submit', 'POST', reflection, token, (200, 409)), range(2)))
        assert any(r.get('status') == 'EVALUATED' for r in results), results
        repeated = request('/checkins/today/submit', 'POST', reflection, token)
        assert repeated['status'] == 'EVALUATED'
        events = request('/stock/events', token=token)
        assert len(events) == 1 and events[0]['provider'] == 'synthetic'
        assert events[0]['newPrice'] == 101 and events[0]['oldPrice'] == 100
        assert request('/stock/summary', token=token)['currentPrice'] == 101
        assert len(request('/stock/chart?range=ALL', token=token)) == 1
        assert request('/stock/events', token=other) == []
        request('/checkins/today/evening', 'PUT', reflection, token, (409,))
        milestone = request('/milestones', 'POST', {'title': 'Finish demo', 'targetDate': '2030-12-31', 'isCompleted': False}, token)
        request('/milestones/' + milestone['id'], 'DELETE', token=other, expected=(404,))
        done = request('/milestones/' + milestone['id'], 'PUT', {'title': 'Finish demo', 'targetDate': '2030-12-31', 'isCompleted': True}, token)
        assert done['isCompleted'] and request('/stock/summary', token=token)['currentPrice'] == 101
        export = request('/users/me/export', token=token)
        assert 'passwordHash' not in export['profile'] and 'token' not in export['profile']
        assert len(export['growthEvents']) == 1 and len(export['checkins']) == 1
        request('/milestones/' + milestone['id'], 'DELETE', token=token, expected=(204,))
        print('PASS: proxy, registration/login, locked goals, isolation, concurrent duplicate submission, scoring, chart, milestones, export.')
    finally:
        for key in (token, other):
            request('/users/me', 'DELETE', token=key, expected=(204,))
            request('/auth/me', token=key, expected=(401,))
    print('PASS: account deletion and invalidated access.')


if __name__ == '__main__':
    run()
