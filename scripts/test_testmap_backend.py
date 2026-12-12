#!/usr/bin/env python3
"""Device-free checks: catalog/routes, deadline ownership, SDK verdict, verify gate."""
import contextlib
import io
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from unittest.mock import patch

sys.dont_write_bytecode = True
import e2e_verify as verify
import generate_testmap as gen
import testmap_agent_device as agent
import testmap_console as console
import testmap_run as runner
import testmap_stop as stop
import testmap_setup as setup


class BackendChecks(unittest.TestCase):
    def test_clamp_pan_selects_a_real_glyph_pixel_when_bbox_center_is_empty(self):
        from testmap_steps import clamp_pan
        before = {"bbox": [550, 350, 650, 450], "fit": [0, 0, 1000, 600],
                  "white": [4, 60, 996, 540], "_mask": {(598, 400), (602, 400)}}
        pan = clamp_pan(before)
        self.assertEqual({"x": 598, "y": 400}, pan["origin"])
        self.assertEqual({"x": 120, "y": 60}, pan["delta"])

    def test_registered_batch_export_captures_before_private_restore(self):
        state = {"phase": "active"}
        spec = {"edge_id": "editor-preview-gestures"}
        order = []
        def capture(current):
            self.assertEqual("active", current["phase"])
            order.append("capture")
            return {"status": "evidence_complete"}
        def restore(current, _log):
            order.append("restore")
            current["phase"] = "restored"
        with patch.object(runner, "capture_font_export", side_effect=capture), \
                patch.object(runner, "_restore_agent_setup", side_effect=restore):
            self.assertEqual(0, runner._finish_agent_setup(spec, state, 0, io.StringIO()))
        self.assertEqual(["capture", "restore"], order)
        self.assertTrue(spec["font_export"]["private_restored"])

    def test_connected_android_tasks_bind_only_selected_serial_in_env(self):
        device = {'id': 'emulator-5554', 'name': 'Selected', 'kind': 'emulator'}
        for task_id, gradle_task in (
            ('l2-android-instrumented', ':app:connectedDebugAndroidTest'),
            ('l2-android-journeys', ':macrobenchmark:connectedBenchmarkAndroidTest'),
        ):
            with self.subTest(task=task_id):
                spec = dict(runner.TASK_SPECS[task_id])
                spec['env'] = {'ANDROID_SERIAL': 'emulator-5556'}
                bound = runner.apply_device(spec, device)
                self.assertIn(gradle_task, bound['cmd'])
                self.assertNotIn('--serial', bound['cmd'])
                self.assertEqual('emulator-5554', bound['env']['ANDROID_SERIAL'])

    def test_manual_run_watch_uses_recorded_qa_device_without_default_probe(self):
        run_id = '20261003T071642-4107cdfe'
        task = {'id': 'edge:launch-to-gallery@android#agent', 'platform': 'android',
                'state': 'running', 'device_request': 'emulator-5556',
                'device': {'id': 'emulator-5556', 'name': 'EWM_E2E_QA_20261003', 'kind': 'emulator'},
                'cmd': ['agent-device', 'test', 'fixture.ad', '--platform', 'android', '--serial', '<device>']}
        record = {'id': run_id, 'state': 'running', 'started': '2026-10-03T07:16:42Z',
                  'source': 'manual', 'device': 'emulator-5556', 'pid': os.getpid(), 'tasks': [task]}
        with tempfile.TemporaryDirectory() as folder, patch.object(runner, 'RUNS_DIR', Path(folder)), patch.object(runner, 'default_watch_slots', side_effect=AssertionError('recorded run must not probe default devices')), patch.object(runner, 'live_snapshot', return_value={}):
            (Path(folder) / (run_id + '.json')).write_text(json.dumps(record))
            handler = object.__new__(console.Handler)
            handler.path = '/api/status'
            replies = []
            handler._json = lambda status, data: replies.append((status, data))
            with patch.object(console, 'MANAGER', runner.RunManager()):
                handler.do_GET()
            status, snap = replies[-1]
            self.assertEqual(200, status)
            self.assertEqual(run_id, snap['id'])
            self.assertEqual('emulator-5556', snap['watch']['device'])
            self.assertEqual('EWM_E2E_QA_20261003', snap['watch']['name'])
            self.assertIsNone(snap['watches']['ios'])
            self.assertEqual('emulator-5556', console._watch_preferred(snap, 'android')['device'])
            self.assertIsNone(console._watch_preferred(snap, 'ios'))

    def test_record_watch_does_not_guess_or_reuse_another_task_device(self):
        old = {'platform': 'android', 'state': 'review_required', 'device': {'id': 'emulator-5554', 'name': 'Old'}}
        current = {'platform': 'android', 'state': 'running', 'cmd': ['agent-device', '--serial', '<device>']}
        with patch.object(runner, 'default_watch_slots', side_effect=AssertionError('no default probe')), patch.object(runner, 'live_snapshot', return_value={}):
            for record in ({'id': 'historical', 'historical': True, 'tasks': [current]},
                           {'id': 'live', 'device': 'auto', 'tasks': [old, current]}):
                self.assertIsNone(runner.project_status(record)['watch'])
            record = {'id': 'explicit', 'device': 'emulator-5556', 'tasks': [current]}
            self.assertEqual('emulator-5556', runner.project_status(record)['watch']['device'])
            ios = {'platform': 'ios', 'state': 'running', 'device': {'id': 'IOS-QA', 'name': 'iOS QA'}}
            record = {'id': 'multi', 'device': 'emulator-5554', 'tasks': [current, ios]}
            snap = runner.project_status(record)
            self.assertIsNone(snap['watch'])
            self.assertEqual('IOS-QA', snap['watches']['ios']['device'])
            self.assertIsNone(runner.watch_from_task({'platform': 'ios', 'device': {'id': 'emulator-5556'}}))
            # Older records can still identify a device explicitly in the command.
            self.assertEqual('emulator-5556', runner.watch_from_task({'platform': 'android', 'cmd': ['agent-device', '--serial', 'emulator-5556']})['device'])

    def _fake_start(self, script, processes):
        popen = subprocess.Popen

        def launch(cmd, **kwargs):
            proc = popen([sys.executable, '-u', '-c', script], **kwargs)
            processes.append(proc)
            return proc

        return patch.object(runner.subprocess, 'Popen', side_effect=launch)

    def test_start_waits_past_warnings_and_uses_one_output_reader(self):
        processes = []
        log = io.StringIO()
        run_id = '20261003T063940-e17629e6'
        script = ('import time\nprint("SyntaxWarning: legacy generator")\n'
                  'print("testmap run not-a-valid-id")\ntime.sleep(.05)\n'
                  f'print("testmap run {run_id}  (not a CI gate)")\n'
                  'print("post-handshake output")\n')
        with self._fake_start(script, processes), patch.object(runner, 'load_status_record', return_value=None), patch.object(runner, 'load_run', return_value={'state': 'review_required'}), patch.object(runner, '_drain_runner_output') as old_drainer, contextlib.redirect_stderr(log):
            result = runner.RunManager().start(['fake-offline-task'])
            self.assertEqual(run_id, result['id'])
            self.assertEqual('review_required', result['state'])
            processes[0].wait(timeout=2)
            deadline = time.monotonic() + 2
            while not processes[0].stdout.closed and time.monotonic() < deadline:
                time.sleep(.01)
            self.assertTrue(processes[0].stdout.closed)
            old_drainer.assert_not_called()
        self.assertIn('SyntaxWarning: legacy generator', log.getvalue())
        self.assertIn('post-handshake output', log.getvalue())

    def test_start_eof_without_run_id_is_an_error_and_reaps_child(self):
        processes = []
        log = io.StringIO()
        with self._fake_start('print("startup failed"); raise SystemExit(7)', processes), patch.object(runner, 'load_status_record', return_value=None), contextlib.redirect_stderr(log):
            with self.assertRaisesRegex(RuntimeError, 'exited without a run id.*startup failed'):
                runner.RunManager().start(['fake-offline-task'])
        self.assertEqual(7, processes[0].returncode)
        self.assertTrue(processes[0].stdout.closed)
        self.assertIn('startup failed', log.getvalue())

    def test_start_timeout_ends_owned_group_even_after_leader_exit(self):
        # A child that inherits stdout must not keep a failed UI launch alive.
        for leader_exits in (False, True):
            processes = []
            script = ('import os,signal,time\n'
                      'signal.signal(signal.SIGTERM,signal.SIG_IGN)\n'
                      'print("warning before a missing handshake")\n')
            if leader_exits:
                script += 'pid=os.fork()\nif pid: os._exit(0)\n'
            script += 'time.sleep(30)\n'
            started = time.monotonic()
            try:
                with self._fake_start(script, processes), patch.object(runner, 'load_status_record', return_value=None), patch.object(runner.RunManager, 'START_TIMEOUT_S', .15), patch.object(runner, 'terminate_process', lambda proc: stop.terminate_process_group(proc, term_s=.1, kill_s=.2)), contextlib.redirect_stderr(io.StringIO()):
                    with self.assertRaisesRegex(RuntimeError, 'runner start timed out'):
                        runner.RunManager().start(['fake-offline-task'])
                self.assertLess(time.monotonic() - started, 2)
                self.assertIsNotNone(processes[0].poll())
                self.assertTrue(processes[0].stdout.closed)
                deadline = time.monotonic() + 1
                while time.monotonic() < deadline:
                    try:
                        os.killpg(processes[0].pid, 0)
                    except ProcessLookupError:
                        break
                    time.sleep(.02)
                else:
                    self.fail('failed start left its owned process group alive')
            finally:
                for proc in processes:
                    stop.terminate_process_group(proc, term_s=.1, kill_s=.2)

    def test_process_failure_cannot_be_hidden_by_success_json(self):
        with tempfile.TemporaryDirectory() as folder:
            evidence = Path(folder)
            for status in ('passed', 'ok', 'completed', 'success'):
                self.assertEqual('failed', agent._coerced_replay_result({'status': status}, 1, evidence)['status'])
                self.assertEqual('executed_review_required', agent._coerced_replay_result({'status': status}, 0, evidence)['status'])
            (evidence / 'replay.log').write_text('REPLAY_DIVERGENCE')
            self.assertEqual('failed', agent._coerced_replay_result({'status': 'passed'}, 0, evidence)['status'])

    def test_missing_historical_source_does_not_create_a_pass(self):
        empty = {'id': '20260912T140000-000c3f44', 'historical': True, 'tasks': [], 'state': 'passed'}
        with tempfile.TemporaryDirectory() as folder, patch.object(runner, 'RUNS_DIR', Path(folder)), patch.object(runner, 'historical_projection', return_value=empty):
            self.assertIsNone(runner.write_historical_projection())
            self.assertEqual([], list(Path(folder).iterdir()))
            (Path(folder) / (empty['id'] + '.json')).write_text(json.dumps(empty))
            self.assertEqual([], runner.run_summaries())
            self.assertEqual(empty, json.loads((Path(folder) / (empty['id'] + '.json')).read_text()))

    def test_catalog_and_page_routes(self):
        nodes, edges = runner.load_map()
        data = gen.catalog_payload(nodes, edges, gen.load_copy())
        legacy = json.loads(gen._html_payload(nodes, edges, gen.load_copy()))
        for key in ('nodes', 'edges', 'summary', 'total', 'edge_plans', 'copy', 'agent', 'artemis'):
            self.assertEqual(data[key], legacy[key])
        self.assertNotIn('layout', data)
        self.assertNotIn('generated', data)
        handler = object.__new__(console.Handler)
        replies = []
        handler._send = lambda *args: replies.append(args)
        with tempfile.TemporaryDirectory() as folder:
            page = Path(folder) / 'index.html'
            page.write_text('<html><head></head><body>new-page</body></html>')
            with patch.object(console, 'WEB_HTML', page), patch.object(console, 'MAP_HTML', page):
                for path in ('/', '/legacy', '/map.html', '/api/catalog'):
                    handler.path = path
                    handler.do_GET()
                    self.assertEqual(200, replies[-1][0])
                    if path == '/api/catalog':
                        self.assertEqual(json.loads(json.dumps(data)), json.loads(replies[-1][1]))
                    else:
                        self.assertIn(b'ewm-confirm-token', replies[-1][1])
                        self.assertIn(b'new-page', replies[-1][1])
        # Execute the actual generated queue-progress branch with a nonempty queue.
        html = gen.render_html(nodes, edges, gen.load_copy())
        begin = html.index('  var q = st.queue || [];', html.index('function renderRunStatus'))
        end = html.index('    var queueSig =', begin)
        snippet = html[begin:end] + '\n}'
        js = 'const st={queue:[{state:"running"}],pause_queue:true}; const $=()=>({style:{},dataset:{}}); const t=x=>x;\n' + snippet
        subprocess.run(['node', '-e', js], check=True, capture_output=True, text=True)

    def test_deadline_owns_descendants_after_leader_exit(self):
        scripts = [
            'import time; time.sleep(30)',
            'import signal,time; signal.signal(signal.SIGTERM,signal.SIG_IGN); time.sleep(30)',
            'import os,signal,time; p=os.fork();\nif p: os._exit(0)\nsignal.signal(signal.SIGTERM,signal.SIG_IGN); time.sleep(30)',
        ]
        sentinel = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(30)'], start_new_session=True)
        try:
            for script in scripts:
                proc = subprocess.Popen([sys.executable, '-c', script], stdout=subprocess.PIPE,
                                        stderr=subprocess.STDOUT, text=True, start_new_session=True)
                log = io.StringIO()
                started = time.monotonic()
                try:
                    with patch.object(runner, 'terminate_process_group',
                                      lambda p: stop.terminate_process_group(p, term_s=.15, kill_s=.2)):
                        code = runner._tee_child(proc, log, False, deadline_s=.15)
                    self.assertEqual(124, code)
                    self.assertIn('HARNESS_TIMEOUT', log.getvalue())
                    self.assertLess(time.monotonic() - started, 2)
                    self.assertIsNotNone(proc.poll())
                    deadline = time.monotonic() + 1
                    while time.monotonic() < deadline:
                        try:
                            os.killpg(proc.pid, 0)
                        except ProcessLookupError:
                            break
                        time.sleep(.02)
                    else:
                        self.fail(f'owned process group {proc.pid} survived timeout')
                    self.assertIsNone(sentinel.poll())
                finally:
                    stop.terminate_process_group(proc, term_s=.1, kill_s=.2)
        finally:
            stop.terminate_process_group(sentinel, term_s=.1, kill_s=.2)

    def test_captured_command_has_same_deadline_boundary(self):
        script = 'import os,signal,time; p=os.fork();\nif p: os._exit(0)\nsignal.signal(signal.SIGTERM,signal.SIG_IGN); time.sleep(30)'
        terminate = stop.terminate_process_group
        started = time.monotonic()
        with patch.object(stop, 'terminate_process_group', lambda p: terminate(p, term_s=.15, kill_s=.2)):
            with self.assertRaises(subprocess.TimeoutExpired):
                stop.run_captured([sys.executable, '-c', script], timeout=.15, text=True)
        self.assertLess(time.monotonic() - started, 2)

    def test_sdk_timeout_is_failed_even_if_outer_process_returned(self):
        with tempfile.TemporaryDirectory() as folder:
            evidence = Path(folder)
            spec = {'edge_id': 'test-edge', 'agent_device_output': folder}
            sdk_error = {'error': {'message': 'TIMEOUT after 180000ms',
                                  'details': {'reason': 'timeout_cleanup_pending', 'timeoutCleanupPending': True}}}
            for exit_code, log in [(1, json.dumps(sdk_error)), (0, json.dumps(sdk_error)), (124, '')]:
                (evidence / 'replay.log').write_text(log)
                (evidence / 'result.json').unlink(missing_ok=True)
                result = agent.ingest_agent_device_result(spec, exit_code)
                self.assertTrue(result['agent_device_result']['timed_out'])
                self.assertEqual('failed', result['agent_device_state'])
                self.assertEqual('timed_out', result['layers']['execution'])
                self.assertFalse(result['human_confirmation'])
            (evidence / 'replay.log').write_text('request: {"timeoutMs": 180000}\ncompleted')
            self.assertFalse(agent._coerced_replay_result(None, 0, evidence)['timed_out'])

    def test_streaming_delivers_output_before_process_exit(self):
        proc = subprocess.Popen([sys.executable, '-c', 'import time; print("ready", flush=True); time.sleep(.2)'],
                                stdout=subprocess.PIPE, text=True, start_new_session=True)
        class Output(io.StringIO):
            saw_live = False
            def write(self, text):
                self.saw_live |= 'ready' in text and proc.poll() is None
                return super().write(text)
        output = Output()
        self.assertEqual(0, runner._tee_child(proc, output, False, deadline_s=2))
        self.assertTrue(output.saw_live)

    def test_optional_capture_cancel_leaves_time_for_restore(self):
        script = 'import signal,time; signal.signal(signal.SIGTERM,signal.SIG_IGN); print("capture started",flush=True); time.sleep(30)'
        started = time.monotonic()
        result = stop.run_captured([sys.executable, '-c', script], timeout=40,
                                   should_stop=lambda: time.monotonic() - started > .15, stop_grace_s=.2)
        self.assertEqual(130, result.returncode)
        self.assertIn('capture started', result.stdout)
        self.assertLess(time.monotonic() - started, 1.5)
        self.assertLess(.25 + .2 * 3 + stop.RESTORE_BUDGET_S, stop.RUNNER_TERM_S)

    def test_prepare_stop_terminates_owned_command_and_skips_setup(self):
        with tempfile.TemporaryDirectory() as folder:
            spec = {'builder': 'agent-device', 'agent_platform': 'ios', 'udid': 'fake-stop', 'edge_id': 'test', 'agent_device_output': folder}
            pid_path = Path(folder) / 'child.pid'
            script = 'import os,signal,time; from pathlib import Path; Path(' + repr(str(pid_path)) + ').write_text(str(os.getpid())); print("preparing",flush=True); signal.signal(signal.SIGTERM,signal.SIG_IGN); time.sleep(30)'
            started = time.monotonic()
            terminate = stop.terminate_process_group
            with patch.object(agent, 'ios_prepare_needed', return_value=True), patch.object(agent, 'prepare_ios_runner_cmd', return_value=[sys.executable, '-c', script]), patch.object(agent, '_prepared_udids', set()) as prepared, patch.object(stop, 'terminate_process_group', lambda proc, **kw: terminate(proc, term_s=.1, kill_s=.2)), patch.object(runner, '_apply_agent_setup') as setup_call:
                code, _, extra = runner.run_task(spec, io.StringIO(), should_stop=lambda: time.monotonic() - started > .2)
                self.assertNotIn('fake-stop', prepared)
            self.assertEqual(130, code)
            self.assertEqual('interrupted', extra['layers']['execution'])
            setup_call.assert_not_called()
            self.assertLess(time.monotonic() - started, 2)
            self.assertIn('HARNESS_CANCELLED', (Path(folder) / 'prepare.log').read_text())
            self.assertIn('preparing', (Path(folder) / 'prepare.log').read_text())
            with self.assertRaises(ProcessLookupError):
                os.killpg(int(pid_path.read_text()), 0)

    def test_prepare_success_and_failure_preserve_actual_exit_status(self):
        for code in (0, 7):
            with tempfile.TemporaryDirectory() as folder:
                spec = {'agent_platform': 'ios', 'udid': 'fake-exit', 'agent_device_output': folder}
                script = 'print("prepare result"); raise SystemExit(' + str(code) + ')'
                with patch.object(agent, 'ios_prepare_needed', return_value=True), patch.object(agent, 'prepare_ios_runner_cmd', return_value=[sys.executable, '-c', script]), patch.object(agent, '_prepared_udids', set()) as prepared:
                    if code:
                        with self.assertRaisesRegex(RuntimeError, 'exit 7'):
                            agent.maybe_prepare_ios_runner(spec, io.StringIO(), should_stop=lambda: False)
                        self.assertNotIn('fake-exit', prepared)
                    else:
                        agent.maybe_prepare_ios_runner(spec, io.StringIO(), should_stop=lambda: False)
                        self.assertIn('fake-exit', prepared)
                self.assertIn('prepare result', (Path(folder) / 'prepare.log').read_text())

    def test_prepare_timeout_preserves_log_and_failed_state(self):
        with tempfile.TemporaryDirectory() as folder:
            spec = {'builder': 'agent-device', 'agent_platform': 'ios', 'udid': 'fake', 'edge_id': 'test', 'agent_device_output': folder}
            error = subprocess.TimeoutExpired(['fake-prepare'], 300, output=b'preparing runner')
            with patch.object(agent, 'ios_prepare_needed', return_value=True), patch.object(agent, 'run_captured', side_effect=error):
                code, cases, extra = runner.run_task(spec, io.StringIO())
            self.assertEqual(124, code)
            self.assertTrue(extra['agent_device_result']['timed_out'])
            self.assertIn('preparing runner', (Path(folder)/'prepare.log').read_text())

    def test_batched_failure_still_releases_session_and_fixture(self):
        with tempfile.TemporaryDirectory() as folder:
            script = Path(folder)/'case.json'
            script.write_text('[]')
            spec = {'builder': 'agent-device', 'agent_device_output': folder, 'cmd': ['fake']}
            with patch.object(runner, 'maybe_prepare_ios_runner'), patch.object(runner, '_apply_agent_setup', return_value={'fixture': True}), patch.object(runner, '_script_from_cmd', return_value=script), patch.object(runner, 'parse_script', return_value=[{'n': 1}]), patch.object(runner, '_run_batched_steps', side_effect=RuntimeError('pipe failed')), patch.object(runner, 'release_agent_session') as release, patch.object(runner, '_restore_agent_setup') as restore:
                with self.assertRaises(RuntimeError):
                    runner.run_task(spec, io.StringIO())
                release.assert_called_once()
                restore.assert_called_once()

    def test_json_bad_first_response_stops_and_restores_fixture(self):
        with tempfile.TemporaryDirectory() as folder:
            script = Path(folder) / 'case.json'
            script.write_text(json.dumps([{'command': 'open', 'input': {'app': 'owned'}},
                                          {'command': 'press', 'input': {'x': 1, 'y': 2}}]))
            spec = {'builder': 'agent-device', 'agent_device_output': folder,
                    'cmd': ['fake', 'batch', '--steps-file', str(script), '--platform', 'android']}
            events, cleanup = [], []
            with patch.object(runner, 'maybe_prepare_ios_runner'), \
                 patch.object(runner, '_apply_agent_setup', return_value={'fixture': True}), \
                 patch.object(runner.subprocess, 'Popen') as spawn, \
                 patch.object(runner, '_tee_child', return_value=0), \
                 patch.object(runner, '_restore_agent_setup', side_effect=lambda *args: cleanup.append('restore')) as restore, \
                 patch.object(runner, 'release_agent_session', side_effect=lambda *args: cleanup.append('close')), \
                 patch.object(runner, '_publish_agent_device_live'):
                code, _, extra = runner.run_task(spec, io.StringIO(),
                    on_step_event=lambda platform, event: events.append(event))
            self.assertEqual(1, code)
            self.assertEqual('failed', extra['agent_device_result']['status'])
            spawn.assert_called_once()
            argv = spawn.call_args.args[0]
            self.assertEqual('open', json.loads(argv[argv.index('--steps') + 1])[0]['command'])
            self.assertEqual(1, argv.count('--json'))
            self.assertEqual([{'type': 'replay_action_start', 'step': 1, 'command': 'open'},
                              {'type': 'replay_action_stop', 'step': 1, 'ok': False}], events)
            restore.assert_called_once_with({'fixture': True}, unittest.mock.ANY)
            self.assertEqual(['restore', 'close'], cleanup)

    def test_verify_streams_and_preserves_failure(self):
        cmd = 'edge:test@ios#agent'
        def task(state):
            return {'id': cmd, 'platform': 'ios', 'state': state,
                    'device_request': 'qa-udid', 'device': {'id': 'qa-udid'}}
        records = [
            ({'state': 'failed', 'tasks': [task('failed'), task('review_required')]}, 2, 'flake'),
            ({'state': 'failed', 'tasks': [task('review_required')]}, 2, 'block'),
            (None, 0, 'block'),
            ({'state': 'review_required', 'tasks': [task('review_required')]}, 0, 'stable'),
        ]
        for record, code, verdict in records:
            def tee(proc, output, tee_stdout):
                self.assertTrue(tee_stdout)
                output.write('testmap run 20261002T000000-abcdef12\n')
                return code
            with patch.object(verify, 'resolve_device', side_effect=lambda platform, request: {'id': request}), patch.object(verify.subprocess, 'Popen'), patch.object(verify, '_tee_child', tee), patch.object(verify, 'load_run', return_value=record):
                rows = verify.collect_stability([{'cmd': cmd, 'platform': 'ios'}], 1, True, ios_device='qa-udid')
            self.assertEqual(verdict, rows[0]['verdict'])
        selected = [{'cmd': cmd, 'platform': 'ios'}]
        with tempfile.TemporaryDirectory() as folder, patch.object(verify, 'select_report', return_value={'agent': selected}), patch.object(verify, 'render_report', return_value='report'), patch.object(verify, 'collect_stability', return_value=[{'verdict': 'flake'}]) as collect, contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(2, verify.main(['--change', 'test', '--run', '--sha', 'test', '--repeats', '3', '--ios-device', 'qa-udid', '--out', str(Path(folder)/'verify.md')]))
            collect.assert_called_once_with(selected, 3, True, android_device=None, ios_device='qa-udid')

    def test_verify_blocks_when_select_report_fails(self):
        failed_report = {
            'ok': False,
            'error': 'missing map.yaml',
            'label': None,
            'paths': [],
            'buckets': {},
            'owners': [],
            'edges': [],
            'docs_only': False,
            'no_hit': False,
            'platform_change': [],
            'agent': [],
            'artemis': [],
            'none_edges': [],
            'suggest_l1': False,
            'suggest_guard': False,
            'shared_ui_all_l1': False,
            'l3': [],
        }
        with tempfile.TemporaryDirectory() as folder, patch.object(verify, 'select_report', return_value=failed_report), contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            out_path = Path(folder) / 'failed-select-verify.md'
            code = verify.main(['--change', 'test select failure', '--run', '--out', str(out_path)])
            self.assertEqual(2, code)
            self.assertIn('error: missing map.yaml', out_path.read_text(encoding='utf-8'))

    def test_verify_binds_both_platforms_without_losing_selected_attempts(self):
        selected = [{'cmd': f'edge:test-{n}@{platform}#agent', 'platform': platform}
                    for platform, count in [('android', 25), ('ios', 22)] for n in range(count)]
        run_id = '20261010T000000-abcdef12'
        record = {
            'state': 'review_required',
            'tasks': [{'id': item['cmd'], 'platform': item['platform'],
                       'device_request': 'emulator-5556' if item['platform'] == 'android' else 'qa-udid',
                       'device': {'id': 'emulator-5556' if item['platform'] == 'android' else 'qa-udid'},
                       'state': 'review_required', 'evidence_dir': f'{run_id}/{item["platform"]}/{k}'}
                      for item in selected for k in range(3)],
        }
        def tee(proc, output, tee_stdout):
            output.write(f'testmap run {run_id}\n')
            return 0
        with patch.object(verify, 'resolve_device', side_effect=lambda platform, request: {'id': request}) as resolve, patch.object(verify.subprocess, 'Popen') as spawn, patch.object(verify, '_tee_child', tee), patch.object(verify, 'load_run', return_value=record):
            rows = verify.collect_stability(selected, 3, True, android_device='emulator-5556', ios_device='qa-udid')
        self.assertEqual([('android', 'emulator-5556'), ('ios', 'qa-udid')], [call.args for call in resolve.call_args_list])
        spawn.assert_called_once()
        call = spawn.call_args
        argv = call.args[0]
        self.assertNotIn('--device', argv)
        self.assertEqual('emulator-5556', argv[argv.index('--android-device') + 1])
        self.assertEqual('qa-udid', argv[argv.index('--ios-device') + 1])
        self.assertEqual('verify', argv[argv.index('--source') + 1])
        self.assertEqual('3', argv[argv.index('--repeat') + 1])
        self.assertEqual([item['cmd'] for item in selected], argv[argv.index('--ios-device') + 2:])
        self.assertEqual('1', call.kwargs['env']['TESTMAP_NO_EXPAND'])
        self.assertEqual(47, len(rows))
        self.assertEqual(141, sum(row['ok'] for row in rows))
        for row in rows:
            self.assertEqual('stable', row['verdict'])
            self.assertEqual([run_id] * 3, row['run_ids'])
            self.assertEqual(3, len(row['evidence']))

    def test_mobile_mirror_only_for_auto_device(self):
        tasks = ['edge:launch-to-about@android#agent']
        twin = ['edge:launch-to-about@android#agent', 'edge:launch-to-about@ios#agent']
        with patch.dict(os.environ, {'TESTMAP_NO_EXPAND': ''}), patch.object(runner, 'expand_task', return_value=[]):
            self.assertEqual(twin, runner.expand_mobile_parallel(tasks, None))
            self.assertEqual(twin, runner.expand_mobile_parallel(tasks, 'auto'))
            self.assertEqual(tasks, runner.expand_mobile_parallel(tasks, 'emulator-5554'))
            self.assertEqual(tasks, runner.expand_mobile_parallel(tasks, 'R5CT10abc'))
            self.assertEqual(tasks, runner.expand_mobile_parallel(tasks, 'Pixel_9_Pro_XL'))
            self.assertEqual([], runner.expand_mobile_parallel(tasks, 'CF9CE125-D6B2-4D40-B634-56C5E5B65CF4'))

    def test_verify_requires_all_bindings_before_resolution_or_spawn(self):
        selected = [{'cmd': f'edge:test@{platform}#agent', 'platform': platform} for platform in ['android', 'ios']]
        for invalid in [None, '', ' ', 'auto', ' AUTO ']:
            with patch.object(verify, 'resolve_device') as resolve, patch.object(verify.subprocess, 'Popen') as spawn:
                with self.assertRaisesRegex(ValueError, '--ios-device'):
                    verify.collect_stability(selected, 3, True, android_device='emulator-5556', ios_device=invalid)
                resolve.assert_not_called()
                spawn.assert_not_called()
        with patch.object(verify, 'resolve_device') as resolve, patch.object(verify.subprocess, 'Popen') as spawn:
            rows = verify.collect_stability(selected, 3, False)
            self.assertEqual(['not_run', 'not_run'], [row['verdict'] for row in rows])
            self.assertEqual([], verify.collect_stability([], 3, True))
            resolve.assert_not_called()
            spawn.assert_not_called()
        with patch.object(verify, 'select_report', return_value={'agent': selected}), patch.object(verify, 'resolve_device') as resolve, patch.object(verify.subprocess, 'Popen') as spawn, contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(2, verify.main(['--change', 'test', '--sha', 'test', '--run', '--android-device', 'emulator-5556']))
            resolve.assert_not_called()
            spawn.assert_not_called()

    def test_verify_uses_existing_resolver_to_refuse_unknown_or_wrong_platform(self):
        devices = sys.modules[verify.resolve_device.__module__]
        catalog = {'android': [{'id': 'emulator-5556'}], 'ios': [{'id': 'qa-udid'}]}
        selected = [{'cmd': f'edge:test@{platform}#agent', 'platform': platform} for platform in ['android', 'ios']]
        for invalid in ['unknown-udid', 'emulator-5556']:
            with patch.object(devices, 'list_devices', return_value=catalog), patch.object(verify.subprocess, 'Popen') as spawn:
                with self.assertRaisesRegex(ValueError, 'unknown ios device'):
                    verify.collect_stability(selected, 3, True, android_device='emulator-5556', ios_device=invalid)
                spawn.assert_not_called()
        with patch.object(verify, 'resolve_device') as resolve, patch.object(verify.subprocess, 'Popen') as spawn:
            with self.assertRaisesRegex(ValueError, 'invalid selected agent platform'):
                verify.collect_stability([{'cmd': 'edge:test@ios#agent', 'platform': 'android'}], 3, True, android_device='emulator-5556')
            resolve.assert_not_called()
            spawn.assert_not_called()

    def test_verify_lane_failure_survives_success_in_other_lane(self):
        selected = [{'cmd': f'edge:test@{platform}#agent', 'platform': platform} for platform in ['android', 'ios']]
        def tee(proc, output, tee_stdout):
            output.write('testmap run 20261010T000000-abcdef12\n')
            return 2
        record = {'state': 'failed', 'tasks': [
            {'id': item['cmd'], 'platform': item['platform'], 'state': 'failed' if item['platform'] == 'android' else 'review_required',
             'device_request': 'emulator-5556' if item['platform'] == 'android' else 'qa-udid',
             'device': {'id': 'emulator-5556' if item['platform'] == 'android' else 'qa-udid'}}
            for item in selected]}
        with patch.object(verify, 'resolve_device', side_effect=lambda platform, request: {'id': request}), patch.object(verify.subprocess, 'Popen') as spawn, patch.object(verify, '_tee_child', tee), patch.object(verify, 'load_run', return_value=record):
            rows = verify.collect_stability(selected, 1, True, android_device='emulator-5556', ios_device='qa-udid')
        spawn.assert_called_once()
        self.assertEqual(['block', 'stable'], [row['verdict'] for row in rows])
        self.assertEqual(rows[0]['run_ids'], rows[1]['run_ids'])

    def test_verify_unexplained_runner_failure_blocks_all_good_rows(self):
        selected = [{'cmd': f'edge:test@{platform}#agent', 'platform': platform} for platform in ['android', 'ios']]
        def tee(proc, output, tee_stdout):
            output.write('testmap run 20261010T000000-abcdef12\n')
            return 2
        record = {'state': 'review_required', 'tasks': [
            {'id': item['cmd'], 'platform': item['platform'], 'state': 'review_required',
             'device_request': 'emulator-5556' if item['platform'] == 'android' else 'qa-udid',
             'device': {'id': 'emulator-5556' if item['platform'] == 'android' else 'qa-udid'}}
            for item in selected]}
        with patch.object(verify, 'resolve_device', side_effect=lambda platform, request: {'id': request}), patch.object(verify.subprocess, 'Popen'), patch.object(verify, '_tee_child', tee), patch.object(verify, 'load_run', return_value=record):
            rows = verify.collect_stability(selected, 1, True, android_device='emulator-5556', ios_device='qa-udid')
        self.assertEqual(['block', 'block'], [row['verdict'] for row in rows])
        self.assertEqual(rows[0]['run_ids'], rows[1]['run_ids'])

    def test_verify_rejects_good_rows_bound_to_other_devices(self):
        selected = [{'cmd': 'edge:test@android#agent', 'platform': 'android'}]
        record = {'state': 'review_required', 'tasks': [
            {'id': selected[0]['cmd'], 'platform': 'android', 'state': 'review_required',
             'device_request': 'emulator-5556', 'device': {'id': 'emulator-5554'}}]}
        def tee(proc, output, tee_stdout):
            output.write('testmap run 20261010T000000-abcdef12\n')
            return 0
        with patch.object(verify, 'resolve_device', return_value={'id': 'emulator-5556'}), patch.object(verify.subprocess, 'Popen'), patch.object(verify, '_tee_child', tee), patch.object(verify, 'load_run', return_value=record):
            rows = verify.collect_stability(selected, 1, True, android_device='emulator-5556')
        self.assertEqual('block', rows[0]['verdict'])
        self.assertEqual('device_binding_missing_or_mismatch', rows[0]['flake_class'])

    def test_dual_device_runner_binds_one_record_without_auto_expansion(self):
        ids = ['edge:a@android#agent', 'edge:b@ios#agent']
        record = {'id': '20261010T000000-abcdef12', 'device': 'auto',
                  'tasks': [{'id': ids[0], 'platform': 'android', 'device_request': 'auto'},
                            {'id': ids[1], 'platform': 'ios', 'device_request': 'auto'}]}
        def resolve(platform, request):
            return {'id': request, 'platform': platform}
        with patch.object(runner, 'resolve_device', side_effect=resolve) as resolver, \
             patch.object(runner, 'expand_task', side_effect=lambda tid, request: [(tid, {'agent_platform': tid.split('@')[1].split('#')[0]})]), \
             patch.object(runner, 'new_record', return_value=record) as create, \
             patch.object(runner, 'expand_mobile_parallel', side_effect=AssertionError('no auto expansion')), \
             patch.object(runner, 'write_record'), patch.object(runner, 'run_record', return_value=0) as execute:
            self.assertEqual(0, runner.run_foreground(ids, source='verify', repeats=3,
                android_device='emulator-5556', ios_device='qa-udid'))
        self.assertEqual([('android', 'emulator-5556'), ('ios', 'qa-udid')],
                         [call.args for call in resolver.call_args_list])
        create.assert_called_once_with(ids, None)
        execute.assert_called_once_with(record)
        self.assertEqual({'android': 'emulator-5556', 'ios': 'qa-udid'}, record['device_requests'])
        self.assertEqual(['emulator-5556'] * 3 + ['qa-udid'] * 3,
                         [task['device_request'] for task in record['tasks']])
        self.assertEqual([{'k': 1, 'n': 3}, {'k': 2, 'n': 3}, {'k': 3, 'n': 3}],
                         [task['repeat'] for task in record['tasks'][:3]])
        self.assertEqual(6, len(record['tasks']))

    def test_dual_device_runner_rejects_ambiguous_or_alias_before_record(self):
        ids = ['edge:a@android#agent', 'edge:b@ios#agent']
        with patch.object(runner, 'new_record') as create, patch.object(runner, 'resolve_device') as resolve:
            with self.assertRaisesRegex(ValueError, '--device cannot be combined'):
                runner.run_foreground(ids, device='auto', android_device='emulator-5556', ios_device='qa-udid')
            with self.assertRaisesRegex(ValueError, '--ios-device requires an exact device ID'):
                runner.run_foreground(ids, android_device='emulator-5556', ios_device='auto')
            create.assert_not_called()
            resolve.assert_not_called()
        with patch.object(runner, 'expand_task', side_effect=lambda tid, request: [(tid, {'agent_platform': tid.split('@')[1].split('#')[0]})]), \
             patch.object(runner, 'new_record') as create, patch.object(runner, 'resolve_device', side_effect=[
            {'id': 'emulator-5556'}, {'id': 'real-udid'}]):
            with self.assertRaisesRegex(ValueError, '--ios-device requires an exact device ID, not an alias'):
                runner.run_foreground(ids, android_device='emulator-5556', ios_device='simulator-alias')
            create.assert_not_called()

    def test_dual_device_runner_rejects_missing_pin_before_live_reset(self):
        ids = ['edge:a@android#agent', 'edge:b@ios#agent']
        with patch.object(runner, 'expand_task', side_effect=lambda tid, request: [(tid, {'agent_platform': tid.split('@')[1].split('#')[0]})]), \
             patch.object(runner, 'resolve_device') as resolve, \
             patch.object(runner, 'new_record') as create, \
             patch.object(runner, 'reset_live_artifacts') as reset:
            with self.assertRaisesRegex(ValueError, 'device pins must match selected mobile platforms: android, ios'):
                runner.run_foreground(ids, android_device='emulator-5556')
            create.assert_not_called()
            reset.assert_not_called()
            resolve.assert_not_called()

    def test_dual_device_cli_passes_both_exact_pins_to_foreground(self):
        ids = ['edge:a@android#agent', 'edge:b@ios#agent']
        with patch.object(runner, 'run_foreground', return_value=0) as foreground:
            self.assertEqual(0, runner.main([
                '--source', 'verify', '--repeat', '3',
                '--android-device', 'emulator-5556', '--ios-device', 'qa-udid', *ids,
            ]))
        foreground.assert_called_once_with(
            ids, None, source='verify', repeats=3, execution_mode='independent',
            android_device='emulator-5556', ios_device='qa-udid',
        )

    def test_dual_device_package_preflight_uses_both_exact_pins(self):
        record = {'device': 'auto', 'device_requests': {'android': 'emulator-5556', 'ios': 'qa-udid'},
                  'execution_mode': 'independent',
                  'tasks': [{'platform': 'android'}, {'platform': 'ios'}]}
        info = {'package': 'me.rosuh.easywatermark', 'version': '3.0.3',
                'version_code': 30003, 'sha256': 'hash'}
        with patch.object(runner, 'product_version', return_value=('3.0.3', 30003)), \
             patch.object(runner, 'resolve_device', side_effect=lambda platform, request: {'id': request}) as resolve, \
             patch.object(runner, 'android_installed', return_value=info) as android, \
             patch.object(runner, 'ios_installed', return_value=info) as ios:
            self.assertEqual('', runner._read_installed_packages(record, io.StringIO()))
        self.assertEqual({('android', 'emulator-5556'), ('ios', 'qa-udid')},
                         {call.args for call in resolve.call_args_list})
        android.assert_called_once_with('emulator-5556')
        ios.assert_called_once_with('qa-udid')
        self.assertEqual({'android', 'ios'}, set(record['packages']))

    def test_verify_refuses_avd_alias_even_in_second_lane_before_any_spawn(self):
        devices = sys.modules[verify.resolve_device.__module__]
        catalog = {'android': [
            {'id': 'emulator-5556', 'avd': 'QA_AVD'},
            {'id': 'emulator-5558', 'avd': 'QA_AVD'},
        ], 'ios': [{'id': 'qa-udid'}]}
        for platforms in [['android'], ['ios', 'android']]:
            selected = [{'cmd': f'edge:test@{platform}#agent', 'platform': platform} for platform in platforms]
            with patch.object(devices, 'list_devices', return_value=catalog) as inventory, patch.object(verify.subprocess, 'Popen') as spawn:
                with self.assertRaisesRegex(ValueError, '--android-device requires an exact device ID, not an alias; use emulator-5556'):
                    verify.collect_stability(selected, 3, True, android_device='QA_AVD', ios_device='qa-udid')
                self.assertEqual(len(platforms), inventory.call_count)
                spawn.assert_not_called()


    def test_fixture_damage_and_restore_stream_in_place_with_no_create_and_fail_closed(self):
        import shlex
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            marker = 'exportfailurerec-' + 'b' * 32
            local = setup.write_png(root / f'ewm-suite-{marker}-A.png', 2, 2, lambda y: b'\x10\x20\x30' * 2)
            valid = local.read_bytes()
            remote = f'/sdcard/{setup.FIXTURE_FOLDER}/{local.name}'
            damaged = f'EWM deliberate source decode failure {marker}'.encode()
            with patch.object(setup, 'adb') as adb:
                self.assertEqual(remote, setup.damage_source('fixture-serial', local.name, marker, root))
                setup.restore_source('fixture-serial', local, remote)
                self.assertEqual(2, adb.call_count)
                for call, expected in zip(adb.call_args_list, (damaged, valid)):
                    serial, argv = call.args
                    self.assertEqual('fixture-serial', serial)
                    self.assertEqual('shell', argv[0])
                    command = shlex.split(argv[1])
                    self.assertEqual(['sh', '-c'], command[:2])
                    self.assertEqual(['testmap-fixture-write', remote], command[3:])
                    self.assertEqual('test -f "$1" && test ! -L "$1" && exec 3<"$1" && test /proc/self/fd/3 -ef "$1" && cat > /proc/self/fd/3', command[2])
                    self.assertEqual({'input_data': expected, 'timeout': 5}, call.kwargs)
                self.assertEqual(damaged, (root / f'ewm-invalid-{marker}.bin').read_bytes())
            unsafe = ['/sdcard/other.png', remote.replace('-A.png', '-B.png'),
                      remote.replace('/ewm-suite-', '/../ewm-suite-'), remote + '; echo unsafe']
            with patch.object(setup, 'adb') as adb:
                for target in unsafe:
                    with self.subTest(target=target), self.assertRaises(ValueError):
                        setup.restore_source('fixture-serial', local, target)
                with self.assertRaises(ValueError):
                    setup.damage_source('fixture-serial', local.name, 'different-' + 'a' * 32, root)
                for payload in (b'', b'x' * (1024 * 1024 + 1)):
                    local.write_bytes(payload)
                    with self.assertRaises(ValueError):
                        setup.restore_source('fixture-serial', local, remote)
                local.unlink()
                backing = root / 'source.png'
                backing.write_bytes(valid)
                local.symlink_to(backing)
                with self.assertRaises(ValueError):
                    setup.restore_source('fixture-serial', local, remote)
                adb.assert_not_called()
            local.unlink()
            local.write_bytes(valid)
            # Missing target, symlink or a device write failure must propagate.
            # There is no retry via push or a direct path write that could recreate it.
            failure = ValueError('device refused existing-file write')
            with patch.object(setup, 'adb', side_effect=failure) as adb:
                for write in (lambda: setup.damage_source('fixture-serial', local.name, marker, root),
                              lambda: setup.restore_source('fixture-serial', local, remote)):
                    with self.assertRaises(ValueError) as caught:
                        write()
                    self.assertIs(failure, caught.exception)
                self.assertEqual(2, adb.call_count)


class CliReviewChecks(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.runs = Path(self.temp.name)
        self.edges = [{"id": "about"}, {"id": "about-x"}]
        self.stack = contextlib.ExitStack()
        self.stack.enter_context(patch.object(runner, "RUNS_DIR", self.runs))
        self.stack.enter_context(
            patch.object(runner, "CONFIRMATIONS_PATH", self.runs / "confirmations.json")
        )
        self.stack.enter_context(patch.object(runner, "_edge_result_cache", None))
        self.stack.enter_context(
            patch.object(runner, "write_historical_projection", lambda: self.runs)
        )
        self.stack.enter_context(
            patch.object(runner, "load_map", return_value=([], self.edges))
        )
        self.addCleanup(self.stack.close)
        self.addCleanup(self.temp.cleanup)

    def write_run(self, run_id, states):
        tasks = []
        for edge, state in states.items():
            row = {
                "id": f"edge:{edge}@android#agent",
                "edge": edge,
                "platform": "android",
                "state": state,
            }
            if edge == "about":
                row["evidence_dir"] = str(self.runs / run_id / "steps")
            tasks.append(row)
        rec = {
            "id": run_id,
            "state": "failed" if "failed" in states.values() else "passed",
            "selection": [],
            "tasks": tasks,
            "started": "2026-09-25T00:00:00Z",
            "finished": "2026-09-25T00:01:00Z",
        }
        (self.runs / f"{run_id}.json").write_text(json.dumps(rec) + "\n", encoding="utf-8")
        runner._edge_result_cache = None

    def run_cli(self, *argv):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = runner.main(list(argv))
        return code, out.getvalue(), err.getvalue()

    def test_review_cli_confirms_latest_lists_stale_and_prints_evidence(self):
        first = "20260925T010000-aaa0001"
        second = "20260925T010100-aaa0002"
        self.write_run(first, {"about": "passed", "about-x": "passed"})

        code, out, _ = self.run_cli("--review", "edge:about@android#agent")

        self.assertEqual(0, code)
        self.assertIn(f"confirmed about run={first}", out)
        self.assertIn(str(self.runs / first / "steps"), out)

        self.write_run(second, {"about": "review_required"})
        code, out, _ = self.run_cli("--review")

        self.assertEqual(0, code)
        self.assertRegex(out, rf"stale\s+about\s+{second}\s+review_required")
        self.assertRegex(out, rf"pending\s+about-x\s+{first}\s+passed")

        code, out, _ = self.run_cli("--review", "about")

        self.assertEqual(0, code)
        self.assertIn(f"confirmed about run={second}", out)

    def test_review_cli_explicit_run_and_revoke(self):
        first = "20260925T010200-aaa0003"
        second = "20260925T010300-aaa0004"
        self.write_run(first, {"about": "passed"})
        self.write_run(second, {"about": "review_required"})

        code, out, _ = self.run_cli("--review", "--run-id", first, "about")

        self.assertEqual(0, code)
        self.assertIn(f"confirmed about run={first}", out)
        saved = json.loads((self.runs / "confirmations.json").read_text(encoding="utf-8"))
        self.assertEqual(first, saved["about"]["run_id"])

        code, out, _ = self.run_cli("--review", "--revoke", "about")

        self.assertEqual(0, code)
        self.assertIn("revoked about", out)
        self.assertEqual(
            {},
            json.loads((self.runs / "confirmations.json").read_text(encoding="utf-8")),
        )

    def test_review_cli_refuses_failed_latest_result(self):
        first = "20260925T010400-aaa0005"
        second = "20260925T010500-aaa0006"
        self.write_run(first, {"about": "passed"})
        self.write_run(second, {"about": "failed"})

        code, _, err = self.run_cli("--review", "about")

        self.assertEqual(1, code)
        self.assertIn("is failed", err)
        self.assertFalse((self.runs / "confirmations.json").exists())


# Fake command-line tools use only this test's temporary directories. They do
# not forward any command to adb, simctl, an installed app, or a device.
FAKE_DEVICE_CLI = r"""#!/usr/bin/env python3
import json, os, pathlib, shlex, shutil, subprocess, sys
root = pathlib.Path(os.environ['FAKE_DEVICE_ROOT'])
args = sys.argv[1:]
with (root / 'calls.jsonl').open('a') as stream:
    stream.write(json.dumps(args) + '\n')
if args[:1] == ['simctl']:
    if args[1] == 'get_app_container': print(root / 'ios')
    elif args[1] == 'terminate': pass
    elif args[1] == 'launch': pass
    else: sys.exit('unexpected simctl operation: ' + repr(args))
    sys.exit(0)
args = args[2:]  # adb -s SERIAL
if args == ['get-state']: print('device')
elif args[0] == 'push':
    target = root / args[2].lstrip('/')
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(args[1], target)
elif args[0] == 'exec-out':
    if (root / 'fail-read').exists(): sys.exit('deliberate backup read failure')
    sys.stdout.buffer.write((root / 'android' / args[4]).read_bytes())
elif args[0] == 'shell':
    command = shlex.split(args[1])
    if command[:1] == ['run-as']:
        operation = command[2:]
        batch = operation[:2] == ['sh', '-c'] and operation[2].startswith('# testmap-private-')
        if batch and (root / 'fail-private-batch').exists(): sys.exit('deliberate batch failure')
        if batch and operation[2].startswith('# testmap-private-absent-restore') and (root / 'fail-absent-delete').exists():
            operation[2] = operation[2].replace('rm -f ', 'false ', 1)
        if batch and operation[2].startswith('# testmap-private-absent-restore') and (root / 'leave-absent-symlink').exists():
            path = shlex.split(operation[2].splitlines()[1])[2]
            operation[2] = operation[2].replace(' && test ! -L ', ' && ln -s missing ' + shlex.quote(path) + ' && test ! -L ', 1)
        if batch and (root / 'ambiguous-private-batch').exists(): print('unexpected acknowledgement', flush=True)
        if batch and operation[2].startswith('# testmap-private-absent-restore') and (root / 'ambiguous-absent-batch').exists():
            print('unexpected acknowledgement', flush=True)
        if (root / 'fail-restore').exists() and operation[:2] == ['sh', '-c'] and 'cat >' in operation[2]:
            sys.exit('deliberate restore failure')
        if (root / 'fail-before-mv').exists() and operation[:2] == ['sh', '-c'] and 'cat >' in operation[2]:
            cat = operation[2].split(' && mv ', 1)[0]
            subprocess.run(['sh', '-c', cat], cwd=root / 'android', input=sys.stdin.buffer.read(), check=True)
            (root / 'cat-completed').touch()
            sys.exit('deliberate failure after cat before mv')
        if (root / 'corrupt-private-write').exists() and operation[:2] == ['sh', '-c'] and 'cat >' in operation[2]:
            code = subprocess.run(operation, cwd=root / 'android', input=b'corrupted private bytes', stdout=sys.stdout.buffer).returncode
            sys.exit(code)
        if (root / 'fail-temp-cleanup').exists() and operation[:2] == ['rm', '-f'] and operation[-1].endswith('.testmap-restore'):
            sys.exit('deliberate temp cleanup failure')
        if (root / 'delay-temp-cleanup').exists() and operation[:2] == ['rm', '-f'] and operation[-1].endswith('.testmap-restore'):
            (root / 'temp-cleanup-started').touch()
            import time
            time.sleep(2.2)
        code = subprocess.run(operation, cwd=root / 'android', input=sys.stdin.buffer.read(), stdout=sys.stdout.buffer).returncode
        sys.exit(code)
    elif command[:2] == ['getprop', 'ro.build.version.sdk']: print('37')
    elif command[:2] == ['pm', 'path']: print('package:/fake.apk')
    elif command[:2] == ['dumpsys', 'package']: print('versionCode=123')
    elif command[:2] == ['content', 'query']: print('Row: 0 _id=1')
    elif command[:2] == ['content', 'delete']:
        delay = root / 'delete-delay'
        if delay.exists():
            (root / 'delete-started').touch()
            import time
            time.sleep(float(delay.read_text()))
    elif command[:1] == ['wm']:
        if len(command) == 2: print('Physical ' + command[1] + ': 1080x1920')
    elif command[:1] == ['mkdir']:
        (root / command[-1].lstrip('/')).mkdir(parents=True, exist_ok=True)
    elif command[:1] == ['rm']:
        for path in command[2:]: (root / path.lstrip('/')).unlink(missing_ok=True)
    elif command[:2] == ['am', 'start'] and (root / 'hang-start').exists():
        (root / 'start-waiting').touch()
        import time
        time.sleep(30)
    elif command[:2] == ['am', 'start'] and (root / 'fail-start').exists(): sys.exit('deliberate start failure')
    elif command[:1] not in [['am'], ['input']]: sys.exit('unexpected shell command: ' + repr(command))
else: sys.exit('unexpected fake device command: ' + repr(args))
"""


def write_fake_ios_tcc(devices: Path, udid: str, decisions: dict) -> Path:
    """A temporary stand-in for a simulator's TCC.db; never a real CoreSimulator path."""
    import sqlite3
    db = devices / udid / 'data' / 'Library' / 'TCC' / 'TCC.db'
    db.parent.mkdir(parents=True, exist_ok=True)
    connection = sqlite3.connect(db)
    try:
        connection.execute('CREATE TABLE IF NOT EXISTS access (service TEXT, client TEXT, auth_value INTEGER)')
        connection.execute('DELETE FROM access')
        connection.executemany('INSERT INTO access VALUES (?, ?, ?)',
                               [(service, setup.IOS_BUNDLE, value) for service, value in decisions.items()])
        connection.commit()
    finally:
        connection.close()
    return db


class SetupSafetyChecks(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        for name in ('android/files/datastore', 'android/shared_prefs', 'ios/Documents', 'tools', 'evidence'):
            (self.root / name).mkdir(parents=True)
        self.cli = self.root / 'tools' / 'adb'
        self.cli.write_text(FAKE_DEVICE_CLI)
        self.cli.chmod(0o700)
        (self.root / 'tools' / 'xcrun').symlink_to(self.cli)
        self.real_make_fixtures = setup.make_fixtures
        self.stack = contextlib.ExitStack()
        self.stack.enter_context(patch.dict(os.environ, {'FAKE_DEVICE_ROOT': str(self.root), 'PATH': str(self.root / 'tools') + os.pathsep + os.environ['PATH']}))
        self.stack.enter_context(patch.object(setup, 'adb_bin', return_value=str(self.cli)))
        self.stack.enter_context(patch.object(setup, 'SETUP_BACKUPS', self.root / 'locks'))
        self.stack.enter_context(patch.object(setup, 'make_fixtures', side_effect=self.fixtures))
        self.stack.enter_context(patch.object(setup, '_device_clock', return_value={"device_ms": 100000, "offset_min_ms": 10, "offset_max_ms": 20}))
        # The fake iOS simulator already holds the "Keep Add Only" Photos decision.
        self.stack.enter_context(patch.object(setup, 'IOS_SIMULATOR_DEVICES', self.root / 'simulators'))
        write_fake_ios_tcc(self.root / 'simulators', 'AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE',
                           {'kTCCServicePhotos': 0, 'kTCCServicePhotosAdd': 2})
        self.addCleanup(self.temp.cleanup)
        self.addCleanup(self.stack.close)

    def test_home_fixture_records_owned_source_without_entering_editor(self):
        state = self.apply()
        self.assertEqual("home", state["setup"])
        self.assertEqual("1", state["source_id"])
        calls = [json.loads(line) for line in (self.root / "calls.jsonl").read_text().splitlines()]
        starts = [call[3] for call in calls if call[2] == "shell" and "am start" in call[3]]
        self.assertTrue(any("android.intent.action.MAIN" in command for command in starts))
        self.assertFalse(any("android.intent.action.SEND" in command for command in starts))
        setup.restore_setup(state)

    def test_gesture_export_requires_registered_marker(self):
        with patch.object(setup, 'android_wait_editor_ready'):
            state = setup.apply_setup('editor', platform='android', folder=self.root / 'evidence',
                                      marker='editorpreviewges', serial='fake-serial')
        setup.begin_font_export(state, 'run-gesture', 'edge:editor-preview-gestures@android#agent@r1of3')
        self.assertEqual(['1'], state['font_export']['baseline_ids'])
        setup.restore_setup(state)

    def test_font_export_multiple_new_rows_are_not_claimed_or_deleted(self):
        with patch.object(setup, 'android_wait_editor_ready'):
            state = setup.apply_setup('editor', platform='android', folder=self.root / 'evidence',
                                      marker='editorfontsystem', serial='fake-serial')
        setup.begin_font_export(state, 'run-font', 'edge:editor-font-system-select-export@android#agent@r1of3')
        self.assertEqual(['1'], state['font_export']['baseline_ids'])
        with patch.object(setup, 'adb_shell', return_value='Row: 0 _id=1\nRow: 1 _id=2\nRow: 2 _id=3') as shell, \
                patch.object(setup, 'export_provider_read') as read:
            with self.assertRaisesRegex(ValueError, 'unique new owned MediaStore row'):
                setup.capture_font_export(state)
            read.assert_not_called()
            self.assertFalse(any(call.args[1:3] == ('content', 'delete') for call in shell.call_args_list))
        self.assertNotIn('export_output', state)
        setup.restore_setup(state)

    def test_font_ios_three_private_pngs_are_archived_before_exact_cleanup(self):
        temporary = self.root / 'ios/tmp'
        temporary.mkdir()
        state = setup.apply_setup('editor', platform='ios', folder=self.root / 'evidence',
                                  marker='editorfontsystem', udid='AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE')
        setup.begin_font_export(state, 'run-font', 'edge:editor-font-system-select-export@ios#agent@r1of3')
        originals = {}
        for number in range(3):
            path = temporary / (f'ewm_out_00000000-0000-0000-0000-{number:012d}.png')
            setup.write_png(path, 2, 2, lambda _y: b'\x0a\x14\x1e' * 2)
            originals[path.name] = path.read_bytes()
        proof = setup.capture_font_export(state)
        self.assertEqual(3, len(proof['outputs']))
        self.assertEqual('verified_deleted', proof['private_cleanup'])
        for item in proof['outputs']:
            self.assertEqual(originals[item['private_name']], Path(item['path']).read_bytes())
            self.assertFalse((temporary / item['private_name']).exists())
        self.assertEqual('pending', proof['photos_asset_identity'])
        setup.restore_setup(state)

    def test_clamp_and_filmstrip_use_home_only_on_android(self):
        for edge in ("editor-clamp-drag", "editor-filmstrip-switch"):
            for platform in ("android", "ios"):
                with self.subTest(edge=edge, platform=platform), patch.object(runner, "apply_setup", return_value={"journal": "owned"}) as call:
                    runner._apply_agent_setup({"setup": "editor", "edge_id": edge, "agent_platform": platform,
                                               "device": {"id": "fake-serial"}, "agent_device_output": str(self.root)}, io.StringIO())
                    self.assertEqual("home" if platform == "android" else "editor", call.call_args.args[0])

    def test_ios_clamp_pan_and_filmstrip_switch_use_visible_logical_coordinates(self):
        # Dedicated iOS QA simulator screenshots are 402x874 logical points. The
        # preview and three thumbnail centers are visible in that viewport.
        import shlex
        scripts = setup.REPO_ROOT / "docs/testing/agent-device/scripts"
        viewport = (0, 0, 402, 874)
        preview = (12, 245, 390, 500)
        strip = (120, 613, 329, 663)

        def inside(point, rect):
            return rect[0] <= point[0] < rect[2] and rect[1] <= point[1] < rect[3]

        clamp = runner.parse_script(scripts / "editor-clamp-drag@ios.ad", "ios")
        single = next(row for row in clamp if row["command"] == "press" and row["args"] == 'id="editorPanel-tile-mode-single"')
        pans = [row for row in clamp if row["command"] == "gesture" and
                shlex.split(row["args"])[0] == "pan"]
        self.assertEqual(1, len(pans))
        _, x, y, dx, dy, duration = shlex.split(pans[0]["args"])
        origin = (int(x), int(y))
        end = (origin[0] + int(dx), origin[1] + int(dy))
        self.assertNotEqual((0, 0), (int(dx), int(dy)))
        self.assertGreater(int(duration), 0)
        self.assertTrue(all(inside(point, viewport) and inside(point, preview) for point in (origin, end)))
        self.assertLess(single["n"], pans[0]["n"])

        film = runner.parse_script(scripts / "editor-filmstrip-switch@ios.ad", "ios")
        taps = [row for row in film if row["command"] == "press" and
                len(row["args"].split()) == 2 and all(part.isdecimal() for part in row["args"].split())]
        self.assertEqual(2, len(taps))
        first, second = [tuple(map(int, row["args"].split())) for row in taps]
        self.assertNotEqual(first, second)
        self.assertTrue(all(inside(point, viewport) and inside(point, strip) for point in (first, second)))
        self.assertGreater(first[0], viewport[2] / 2)  # B right of centered A.
        self.assertLess(second[0], viewport[2] / 2)  # A left after B recenters.

    def mixed_private_backup(self):
        names = setup.ANDROID_CONFIG + setup.EXPORT_CONTROL_PATHS
        backup = {name: (b'original\x00user preferences\xff' if index == 1 else None)
                  for index, name in enumerate(names)}
        for name in names:
            (self.root / 'android' / name).write_bytes(b'test-created private data')
        return backup

    def test_restore_private_mixed_four_paths_bounded_roundtrips_and_exact_bytes(self):
        backup = self.mixed_private_backup()
        setup.restore_private('fake-serial', backup)
        calls = [json.loads(line) for line in (self.root / 'calls.jsonl').read_text().splitlines()]
        # 1 temp preflight + 1 force-stop + 5 atomic write/raw readback + 1 absent batch.
        self.assertEqual(8, len(calls))
        for name, original in backup.items():
            path = self.root / 'android' / name
            self.assertEqual(original, path.read_bytes() if path.exists() else None)
        self.assertFalse(list(self.root.rglob('*.testmap-restore')))
        import shlex
        scripts = [shlex.split(call[3])[4] for call in calls
                   if call[2] == 'shell' and shlex.split(call[3])[:4] == ['run-as', setup.ANDROID_PACKAGE, 'sh', '-c']]
        self.assertTrue(scripts[0].startswith('# testmap-private-temp-preflight'))
        self.assertTrue(scripts[-1].startswith('# testmap-private-absent-restore'))
        absent = [name for name, data in backup.items() if data is None]
        self.assertEqual(sorted(absent, key=scripts[-1].index), absent)

    def test_restore_private_late_temp_regular_or_symlink_rejects_before_any_mutation(self):
        backup = self.mixed_private_backup()
        residue = self.root / 'android' / (list(backup)[-1] + '.testmap-restore')
        for symlink in (False, True):
            with self.subTest(symlink=symlink):
                if symlink:
                    residue.symlink_to(self.root / 'unclaimed-missing-target')
                else:
                    residue.write_bytes(b'unclaimed writer bytes')
                before = {name: (self.root / 'android' / name).read_bytes() for name in backup}
                (self.root / 'calls.jsonl').write_text('')
                with self.assertRaises(setup.SetupRestoreError):
                    setup.restore_private('fake-serial', backup)
                self.assertEqual(before, {name: (self.root / 'android' / name).read_bytes() for name in backup})
                self.assertEqual(1, len((self.root / 'calls.jsonl').read_text().splitlines()))
                self.assertTrue(residue.is_symlink() if symlink else residue.read_bytes() == b'unclaimed writer bytes')
                residue.unlink()

    def test_present_restore_failure_does_not_delete_absent_paths(self):
        backup = self.mixed_private_backup()
        (self.root / 'fail-before-mv').touch()
        with self.assertRaises(ValueError):
            setup.restore_private('fake-serial', backup)
        for name, data in backup.items():
            self.assertTrue((self.root / 'android' / name).exists())
            self.assertEqual(b'test-created private data', (self.root / 'android' / name).read_bytes())
        self.assertFalse(list(self.root.rglob('*.testmap-restore')))

    def test_present_byte_mismatch_keeps_absent_paths_and_recovery_lease(self):
        original = b'original user bytes\x00\xff'
        path = self.root / 'android' / setup.ANDROID_CONFIG[1]
        path.write_bytes(original)
        state = self.apply_cancel()
        (self.root / 'corrupt-private-write').touch()
        with self.assertRaisesRegex(setup.SetupRestoreError, 'byte mismatch'):
            setup.restore_setup(state)
        self.assertTrue((self.root / 'android' / setup.EXPORT_CONTROL).exists())
        self.assertTrue(Path(state['lock']).exists())
        retained = setup.load_setup_backup(Path(state['journal']))
        self.assertEqual(original, retained['private_backup'][setup.ANDROID_CONFIG[1]])
        (self.root / 'corrupt-private-write').unlink()
        setup.restore_setup(retained)
        self.assertEqual(original, path.read_bytes())

    def test_absent_batch_verifies_dangling_symlink_instead_of_rm_success(self):
        state = self.apply_cancel()
        (self.root / 'leave-absent-symlink').touch()
        with self.assertRaises(setup.SetupRestoreError):
            setup.restore_setup(state)
        path = self.root / 'android' / setup.ANDROID_CONFIG[0]
        self.assertTrue(path.is_symlink())
        self.assertTrue(Path(state['lock']).exists())
        (self.root / 'leave-absent-symlink').unlink()
        setup.restore_setup(setup.load_setup_backup(Path(state['journal'])))
        self.assertFalse(path.is_symlink())
        self.assertFalse(path.exists())

    def test_batch_roundtrips_leave_provider_time_in_original_shared_budget(self):
        original = b'original user bytes for bounded restore'
        path = self.root / 'android' / setup.ANDROID_CONFIG[1]
        path.write_bytes(original)
        state = self.apply_cancel()
        (self.root / 'delete-delay').write_text('2.2')
        real_run = setup._run
        charged = []
        def roundtrip(argv, **kwargs):
            try:
                return real_run(argv, **kwargs)
            finally:
                deadline = setup._CLEANUP_DEADLINE.get()
                if deadline is not None:
                    # Charge controlled transport overhead without sleeps or changing
                    # the configured 8s budget. The actual provider still blocks 2.2s.
                    setup._CLEANUP_DEADLINE.set(deadline - .35)
                    charged.append(argv)
        with patch.object(setup, '_run', side_effect=roundtrip):
            setup.restore_setup(state)
        # Existing optional observer capture is unchanged (3 fake roundtrips;
        # its device clock is already stubbed), then private 8 + fixture cleanup 2.
        self.assertEqual(13, len(charged))
        self.assertEqual(8, setup.RESTORE_BUDGET_S)
        self.assertEqual(original, path.read_bytes())
        self.assertFalse(Path(state['lock']).exists())
        self.assertTrue((self.root / 'delete-started').exists())
        self.assertFalse(list(self.root.rglob('*.testmap-restore')))

    def test_private_batch_nonzero_ambiguous_ack_and_absent_delete_fail_retain_lease(self):
        for flag in ('fail-private-batch', 'ambiguous-private-batch', 'ambiguous-absent-batch', 'fail-absent-delete'):
            with self.subTest(flag=flag):
                original = b'original user preference bytes\x00\xff'
                path = self.root / 'android' / setup.ANDROID_CONFIG[1]
                path.write_bytes(original)
                state = self.apply_cancel()
                (self.root / flag).touch()
                with self.assertRaises(setup.SetupRestoreError):
                    setup.restore_setup(state)
                retained = setup.load_setup_backup(Path(state['journal']))
                self.assertEqual('restoring', retained['phase'])
                self.assertTrue(retained['restore_errors'])
                self.assertTrue(Path(state['lock']).exists())
                self.assertEqual(original, retained['private_backup'][setup.ANDROID_CONFIG[1]])
                if flag == 'fail-absent-delete':
                    self.assertEqual(original, path.read_bytes())
                    self.assertTrue((self.root / 'android' / setup.EXPORT_CONTROL).exists())
                if flag == 'ambiguous-absent-batch':
                    self.assertEqual(original, path.read_bytes())
                (self.root / flag).unlink()
                setup.restore_setup(retained)  # Separate fake-device reviewed recovery.
                self.assertEqual(original, path.read_bytes())
                self.assertFalse(Path(state['lock']).exists())
                for name, data in retained['private_backup'].items():
                    if data is None: self.assertFalse((self.root / 'android' / name).exists())

    def test_observe_setup_exif_before_import_and_cleanup_failure_retains_lock(self):
        import hashlib
        from PIL import Image
        observed=[]
        def push(serial,fixtures):
            with Image.open(fixtures['A']) as image:
                observed.append(image.getexif().get(270))
        with patch.object(setup,'make_fixtures',side_effect=self.real_make_fixtures),patch.object(setup,'push_android_fixtures',side_effect=push),patch.object(setup,'android_wait_editor_ready'):
            state=setup.apply_setup('editor',platform='android',folder=self.root/'evidence',marker='exportsavesucces',serial='fake-serial',export_success_run_id='run-success')
        self.assertEqual([state['export_source']['sentinel']],observed)
        self.assertEqual(hashlib.sha256(Path(state['fixtures']['A']).read_bytes()).hexdigest(),state['export_source']['sha256'])
        self.assertNotIn('armed',state['export_control'])
        self.assertEqual(set(setup.ANDROID_CONFIG+setup.EXPORT_CONTROL_PATHS),set(state['private_backup']))
        fields={'_id':'77','_display_name':'ewm_123.png','relative_path':'Pictures/EasyWaterMark/','owner_package_name':setup.ANDROID_PACKAGE,
            'mime_type':'image/png','is_pending':'0','_size':'5','width':'960','height':'640'}
        state['export_output']={'uri':setup.MEDIA+'/77','fields':fields,'sha256':'a'*64,'cleanup':'claimed'}
        setup._save_setup(state)
        with patch.object(setup,'_restore_export_output',side_effect=ValueError('claimed cleanup failed')):
            with self.assertRaises(setup.SetupRestoreError):setup.restore_setup(state)
        self.assertTrue(Path(state['lock']).exists())
        self.assertEqual('restoring',setup.load_setup_backup(Path(state['journal']))['phase'])
        self.assertTrue(state['restore_errors'])
        for name in state['private_backup']:
            self.assertIsNone(setup.read_private('fake-serial',name))
        # Fake-device recovery after separate reviewed cleanup; never delete a real foreign row.
        state['export_output']['cleanup']='verified_deleted';setup._save_setup(state)
        setup.restore_setup(state)
        self.assertFalse(Path(state['lock']).exists())

    def apply_ios_control(self, mode="hold-next", run_id="run-1"):
        with patch.object(setup, "_ios_device_clock", return_value={"device_ms": 100000, "offset_min_ms": -2, "offset_max_ms": 2}):
            return setup.apply_setup("editor", platform="ios", folder=self.root / "evidence",
                                     marker="exportcancel" if mode == "hold-next" else "exportfailurerec",
                                     udid="AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE", ios_export_run_id=run_id,
                                     ios_export_mode=mode)

    def test_ios_capture_hooks_launch_only_after_export_fixture_is_armed(self):
        actual_simctl = setup.simctl
        observed = []
        def inspect_launch(udid, *args, **kwargs):
            if args[0] == "launch":
                marker = json.loads((self.root / "ios" / setup.IOS_EXPORT_CONTROL).read_text())
                observed.append((args, marker["mode"], (self.root / "ios" / setup.IOS_EXPORT_FIXTURE).is_file()))
            return actual_simctl(udid, *args, **kwargs)
        with patch.object(setup, "simctl", side_effect=inspect_launch):
            state = self.apply_ios_control()
        self.assertEqual([(("launch", "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
                            setup.IOS_BUNDLE, "-storeCaptureHooks"), "hold-next", True)], observed)
        setup.restore_setup(state)

    def test_ios_home_setup_does_not_launch_capture_hooks(self):
        state = self.apply("ios", "home")
        calls = [json.loads(row) for row in (self.root / "calls.jsonl").read_text().splitlines()]
        self.assertFalse(any(row[:2] == ["simctl", "launch"] for row in calls))
        setup.restore_setup(state)

    def test_ios_export_both_modes_restore_five_original_files_and_unique_fixture(self):
        import hashlib
        original = {name: (b"old events" if name == setup.IOS_EXPORT_EVENTS else None)
                    for name in setup.IOS_CONFIG + setup.IOS_EXPORT_PATHS}
        (self.root / "ios" / setup.IOS_EXPORT_EVENTS).write_bytes(b"old events")
        hashes = []
        for mode in ("hold-next", "fail-next"):
            state = self.apply_ios_control(mode)
            self.assertEqual(original, state["private_backup"])
            png = (self.root / "ios" / setup.IOS_EXPORT_FIXTURE).read_bytes()
            runner._verify_cancel_png(self.root / "ios" / setup.IOS_EXPORT_FIXTURE)
            self.assertRegex(png, rb"testmap-run\x00run-1:[a-f0-9]{32}")
            hashes.append(hashlib.sha256(png).hexdigest())
            marker = json.loads((self.root / "ios" / setup.IOS_EXPORT_CONTROL).read_text())
            self.assertEqual({"mode", "run_id", "fixture_id", "expires_at_ms"}, set(marker))
            self.assertEqual(mode, marker["mode"])
            (self.root / "ios" / setup.IOS_EXPORT_CONTROL).unlink()
            events = [{"run_id": "old", "private": "must not escape"}] + [
                {"run_id": "run-1", "event": event, "timestamp_ms": 100100 + n}
                for n, event in enumerate(("ready", "entered", "cancelled" if mode == "hold-next" else "failed", "cleared"))]
            (self.root / "ios" / setup.IOS_EXPORT_EVENTS).write_text("\n".join(map(json.dumps, events)))
            with patch.object(setup, "_ios_device_clock", return_value={"device_ms": 101000}):
                setup.restore_setup(state)
            public = json.loads((self.root / "evidence/export-control-events.json").read_text())
            self.assertTrue(public["fixture_matches"])
            self.assertTrue(public["marker_absent"])
            self.assertEqual(events[1:], public["events"])
            self.assertNotIn("must not escape", json.dumps(public))
            for name, data in original.items():
                self.assertEqual(data, setup._read_ios_private(self.root / "ios", name))
            self.assertFalse(Path(state["lock"]).exists())
        self.assertNotEqual(*hashes)

    def test_ios_active_control_and_foreign_temp_are_preserved(self):
        marker = self.root / "ios" / setup.IOS_EXPORT_CONTROL
        marker.write_text(json.dumps({"mode": "hold-next", "run_id": "other", "fixture_id": "testmap-export-fixture", "expires_at_ms": 150000}))
        with patch.object(setup, "ios_terminate") as terminate:
            with self.assertRaisesRegex(ValueError, "active or unrecognised"):
                self.apply_ios_control()
            terminate.assert_not_called()
        self.assertEqual("other", json.loads(marker.read_text())["run_id"])
        marker.unlink()
        temporary = marker.with_name(marker.name + ".testmap-restore")
        temporary.write_bytes(b"foreign")
        with self.assertRaises(setup.SetupRestoreError): self.apply_ios_control()
        self.assertEqual(b"foreign", temporary.read_bytes())

    def test_ios_publish_failure_cleans_owned_temp_and_restores_absence(self):
        real_replace = setup.os.replace
        def fail_publish(source, target):
            if str(source).endswith("testmap-export-control.json.testmap-restore"):
                raise OSError("after write before replace")
            return real_replace(source, target)
        with patch.object(setup.os, "replace", side_effect=fail_publish):
            with self.assertRaisesRegex(OSError, "after write"):
                self.apply_ios_control()
        for name in setup.IOS_EXPORT_PATHS:
            self.assertIsNone(setup._read_ios_private(self.root / "ios", name))
            self.assertFalse((self.root / "ios" / (name + ".testmap-restore")).exists())
        self.assertFalse(list((self.root / "locks").glob("*.json")))

    def test_ios_control_restore_refuses_missing_backup_foreign_temp_and_new_container(self):
        state = self.apply_ios_control()
        incomplete = dict(state, private_backup=dict(state["private_backup"]))
        incomplete["private_backup"].pop(setup.IOS_EXPORT_FIXTURE)
        with self.assertRaises(ValueError): setup.restore_setup(incomplete)
        temporary = self.root / "ios" / (setup.IOS_EXPORT_EVENTS + ".testmap-restore")
        temporary.write_bytes(b"foreign")
        with self.assertRaises(setup.SetupRestoreError): setup.restore_setup(state)
        self.assertTrue(Path(state["lock"]).exists())
        self.assertEqual(b"foreign", temporary.read_bytes())
        temporary.unlink()
        alias = self.root / "container-alias"
        alias.symlink_to(self.root / "ios", target_is_directory=True)
        with patch.object(setup, "simctl", return_value=str(alias)):
            with self.assertRaisesRegex(setup.SetupRestoreError, "Unsafe iOS restore container"):
                setup.restore_setup(state)
        self.assertTrue(Path(state["lock"]).exists())
        other = self.root / "other-container"
        other.mkdir()
        with patch.object(setup, "simctl", return_value=str(other)):
            with self.assertRaises(setup.SetupRestoreError): setup.restore_setup(state)
        self.assertTrue(Path(state["lock"]).exists())
        with patch.object(setup, "_ios_device_clock", return_value={"device_ms": 101000}): setup.restore_setup(state)

    def test_ios_private_symlink_and_failed_owned_temp_cleanup_fail_closed(self):
        target = self.root / "untouched"
        target.write_bytes(b"private original")
        control_path = self.root / "ios" / setup.IOS_EXPORT_CONTROL
        control_path.symlink_to(target)
        with self.assertRaisesRegex(ValueError, "Unsafe iOS"):
            self.apply_ios_control()
        self.assertEqual(b"private original", target.read_bytes())
        control_path.unlink()
        real_replace, real_unlink = setup.os.replace, Path.unlink
        def fail_publish(source, destination):
            if str(source).endswith("testmap-export-control.json.testmap-restore"):
                raise OSError("publish failed")
            return real_replace(source, destination)
        def fail_cleanup(path, *args, **kwargs):
            if str(path).endswith("testmap-export-control.json.testmap-restore"):
                raise OSError("owned temp cleanup failed")
            return real_unlink(path, *args, **kwargs)
        with patch.object(setup.os, "replace", side_effect=fail_publish), patch.object(Path, "unlink", fail_cleanup):
            with self.assertRaises(setup.SetupRestoreError): self.apply_ios_control()
        journals = [setup.load_setup_backup(path) for path in (self.root / "evidence").glob("setup-backup-*.json")]
        state = next(state for state in journals if state["phase"] == "restoring")
        self.assertTrue(Path(state["lock"]).exists())
        temporary = control_path.with_name(control_path.name + ".testmap-restore")
        self.assertTrue(temporary.is_file())
        temporary.unlink()  # Fake-device recovery only; never delete foreign real files.
        setup.restore_setup(state)

    def test_ios_clock_pairs_reject_disjoint_kernel_clock_and_wall_jumps(self):
        base = 1700000000000
        def sample(pair="1180 1700000000180 1180", wall=(base, base+200), mono=(500, 700)):
            with patch.object(setup, "simctl", return_value=pair), \
                 patch.object(setup.time, "clock_gettime_ns", side_effect=[n*1000000 for n in (1000,1000,1200,1200)]), \
                 patch.object(setup.time, "time_ns", side_effect=[n*1000000 for n in wall]), \
                 patch.object(setup.time, "monotonic_ns", side_effect=[n*1000000 for n in mono]):
                return setup._ios_device_clock("AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE")
        self.assertEqual((-2,2), tuple(sample()[key] for key in ("offset_min_ms","offset_max_ms")))
        # Separate floor-to-ms conversions can make a constant offset's host
        # intervals miss by one ms in either direction. Two ms is disjoint.
        for wall, mono in (((base,base+199),(500,699)), ((base,base+201),(500,701))):
            clock = sample(wall=wall, mono=mono)
            self.assertLessEqual(clock["offset_min_ms"], 0)
            self.assertGreaterEqual(clock["offset_max_ms"], 0)
        for kwargs in ({"pair":"180 1700000000180 180"}, {"wall":(base,base+198)},
                       {"wall":(base,base+202)}, {"wall":(base+200,base)},
                       {"mono":(500,900)}, {"pair":"bad"}):
            with self.assertRaises(ValueError): sample(**kwargs)

    def fixtures(self, folder, marker, *, keys=None):
        path = Path(folder) / f'ewm-suite-{marker}-A.png'
        path.write_bytes(b'synthetic image')
        return {'A': path}

    def apply(self, platform='android', kind='home'):
        return setup.apply_setup(kind, platform=platform, folder=self.root / 'evidence', marker='edge',
                                 serial='fake-serial' if platform == 'android' else None,
                                 udid='AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE' if platform == 'ios' else None)

    def _gallery_permission_harness(self, *, granted=False, partial=False, fail_revoke=False):
        main = "android.permission.READ_MEDIA_IMAGES"
        partial_name = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        baseline = {"sdk": 35, "grants": {
            main: {"granted": granted, "flags": " USER_SENSITIVE_WHEN_GRANTED|USER_SENSITIVE_WHEN_DENIED"},
            partial_name: {"granted": partial, "flags": " USER_SENSITIVE_WHEN_GRANTED|USER_SENSITIVE_WHEN_DENIED"},
        }}
        current = json.loads(json.dumps(baseline))
        calls = []
        original_shell = setup.adb_shell

        def shell(serial, *parts, **kwargs):
            if parts[:2] == ("pm", "grant"):
                calls.append("grant")
                current["grants"][main]["granted"] = True
                return ""
            if parts[:2] == ("pm", "revoke"):
                calls.append("revoke")
                if fail_revoke:
                    raise ValueError("injected revoke failure")
                current["grants"][main]["granted"] = False
                return ""
            return original_shell(serial, *parts, **kwargs)

        def read(_serial):
            return json.loads(json.dumps(current))

        return baseline, current, calls, shell, read

    def test_gallery_permission_parser_uses_api_specific_runtime_grant(self):
        for sdk, name, partial in ((32, "READ_EXTERNAL_STORAGE", False), (35, "READ_MEDIA_IMAGES", True)):
            with self.subTest(sdk=sdk):
                raw = f"android.permission.{name}: granted=false, flags=[ USER_SENSITIVE_WHEN_DENIED]"
                if partial:
                    raw += "\nandroid.permission.READ_MEDIA_VISUAL_USER_SELECTED: granted=false, flags=[ USER_SENSITIVE_WHEN_DENIED]"
                def shell(_serial, *parts, **_kwargs):
                    return str(sdk) if parts[0] == "getprop" else raw
                with patch.object(setup, "adb_shell", side_effect=shell):
                    observed = setup.read_gallery_permission("fake-serial")
                self.assertEqual(sdk, observed["sdk"])
                self.assertEqual(2 if partial else 1, len(observed["grants"]))
                self.assertFalse(observed["grants"][f"android.permission.{name}"]["granted"])

    def test_gallery_permission_dispatch_is_only_android_launch_to_gallery(self):
        spec = {"setup": "home", "agent_platform": "android", "device": {"id": "fake-serial"},
                "agent_device_output": str(self.root / "evidence"), "edge_id": "launch-to-gallery"}
        with patch.object(runner, "apply_setup", return_value={"journal": "fake.json"}) as apply:
            runner._apply_agent_setup(spec, io.StringIO())
            self.assertTrue(apply.call_args.kwargs["gallery_permission"])
            spec["edge_id"] = "about-in-app-gallery"
            runner._apply_agent_setup(spec, io.StringIO())
            self.assertNotIn("gallery_permission", apply.call_args.kwargs)
            spec["edge_id"] = "launch-to-gallery"
            spec["agent_platform"] = "ios"
            spec["device"] = {"id": "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE"}
            runner._apply_agent_setup(spec, io.StringIO())
            self.assertNotIn("gallery_permission", apply.call_args.kwargs)

    def test_gallery_temporary_grant_restores_exact_baseline(self):
        baseline, current, calls, shell, read = self._gallery_permission_harness()
        with patch.object(setup, "adb_shell", side_effect=shell), patch.object(setup, "read_gallery_permission", side_effect=read):
            state = setup.apply_setup("home", platform="android", folder=self.root / "evidence",
                                      marker="launchtogallery", serial="fake-serial", gallery_permission=True)
            self.assertEqual(["grant"], calls)
            self.assertTrue(current["grants"]["android.permission.READ_MEDIA_IMAGES"]["granted"])
            self.assertEqual(baseline, setup.load_setup_backup(Path(state["journal"]))["gallery_permission"]["baseline"])
            setup.restore_setup(state)
            self.assertEqual(["grant", "revoke"], calls)
            self.assertEqual(baseline, current)
            self.assertEqual("restored", state["phase"])

    def test_gallery_setup_failure_after_grant_restores_permission(self):
        baseline, current, calls, shell, read = self._gallery_permission_harness()
        with patch.object(setup, "adb_shell", side_effect=shell), patch.object(setup, "read_gallery_permission", side_effect=read), patch.object(setup, "push_android_fixtures", side_effect=ValueError("injected fixture failure")):
            with self.assertRaisesRegex(ValueError, "injected fixture failure"):
                setup.apply_setup("home", platform="android", folder=self.root / "evidence",
                                  marker="launchtogallery", serial="fake-serial", gallery_permission=True)
        self.assertEqual(["grant", "revoke"], calls)
        self.assertEqual(baseline, current)
        self.assertFalse(list((self.root / "locks").glob("*.json")))

    def test_gallery_existing_full_grant_and_partial_state_are_untouched(self):
        baseline, current, calls, shell, read = self._gallery_permission_harness(granted=True, partial=True)
        with patch.object(setup, "adb_shell", side_effect=shell), patch.object(setup, "read_gallery_permission", side_effect=read):
            state = setup.apply_setup("home", platform="android", folder=self.root / "evidence",
                                      marker="launchtogallery", serial="fake-serial", gallery_permission=True)
            setup.restore_setup(state)
        self.assertEqual([], calls)
        self.assertEqual(baseline, current)

    def test_gallery_denied_partial_or_user_fixed_is_not_overridden(self):
        for partial, user_fixed in ((True, False), (False, True)):
            with self.subTest(partial=partial, user_fixed=user_fixed):
                baseline, current, calls, shell, read = self._gallery_permission_harness(partial=partial)
                if user_fixed:
                    current["grants"]["android.permission.READ_MEDIA_IMAGES"]["flags"] += "|USER_FIXED"
                with patch.object(setup, "adb_shell", side_effect=shell), patch.object(setup, "read_gallery_permission", side_effect=read):
                    with self.assertRaisesRegex(ValueError, "refusing to override"):
                        setup.apply_setup("home", platform="android", folder=self.root / "evidence",
                                          marker="launchtogallery", serial="fake-serial", gallery_permission=True)
                self.assertEqual([], calls)
                self.assertFalse(list((self.root / "locks").glob("*.json")))

    def test_gallery_revoke_failure_retains_lock_for_reviewed_recovery(self):
        baseline, current, calls, shell, read = self._gallery_permission_harness(fail_revoke=True)
        with patch.object(setup, "adb_shell", side_effect=shell), patch.object(setup, "read_gallery_permission", side_effect=read):
            state = setup.apply_setup("home", platform="android", folder=self.root / "evidence",
                                      marker="launchtogallery", serial="fake-serial", gallery_permission=True)
            with self.assertRaises(setup.SetupRestoreError):
                setup.restore_setup(state)
            self.assertTrue(Path(state["lock"]).is_file())
            self.assertEqual("restoring", setup.load_setup_backup(Path(state["journal"]))["phase"])
        original_shell = setup.adb_shell
        def recover(serial, *parts, **kwargs):
            if parts[:2] == ("pm", "revoke"):
                current["grants"]["android.permission.READ_MEDIA_IMAGES"]["granted"] = False
                return ""
            return original_shell(serial, *parts, **kwargs)
        with patch.object(setup, "adb_shell", side_effect=recover), patch.object(setup, "read_gallery_permission", side_effect=read):
            setup.restore_setup(setup.load_setup_backup(Path(state["journal"])))
        self.assertEqual(baseline, current)
        self.assertFalse(Path(state["lock"]).exists())

    def test_private_write_failure_after_cat_cleans_temp_when_original_absent(self):
        name = setup.ANDROID_CONFIG[0]
        destination = self.root / "android" / name
        temporary = destination.with_name(destination.name + ".testmap-restore")
        (self.root / "fail-before-mv").touch()
        with self.assertRaisesRegex(ValueError, "after cat before mv"):
            setup.write_private("fake-serial", name, b"partial new bytes")
        self.assertTrue((self.root / "cat-completed").exists())
        self.assertFalse(destination.exists())
        self.assertFalse(temporary.exists())
        setup.restore_private("fake-serial", {name: None})
        self.assertFalse(destination.exists())
        self.assertFalse(temporary.exists())

    def test_existing_private_temp_is_never_overwritten_or_removed(self):
        name = setup.ANDROID_CONFIG[0]
        destination = self.root / "android" / name
        temporary = destination.with_name(destination.name + ".testmap-restore")
        temporary.write_bytes(b"another unfinished writer")
        with self.assertRaises(setup.SetupRestoreError):
            setup.write_private("fake-serial", name, b"new bytes")
        with self.assertRaises(setup.SetupRestoreError):
            setup.restore_private("fake-serial", {name: None})
        self.assertFalse(destination.exists())
        self.assertEqual(b"another unfinished writer", temporary.read_bytes())

    def test_cancel_temp_cleanup_failure_retains_recovery_lock_for_absent_original(self):
        (self.root / "fail-before-mv").touch()
        (self.root / "fail-temp-cleanup").touch()
        with self.assertRaises(setup.SetupRestoreError): self.apply_cancel()
        journals = list((self.root / "evidence").glob("setup-backup-*.json"))
        self.assertEqual(1, len(journals))
        state = setup.load_setup_backup(journals[0])
        self.assertIsNone(state["private_backup"][setup.EXPORT_EVENTS])
        self.assertTrue(Path(state["lock"]).exists())
        self.assertTrue(state["restore_errors"])
        temporary = self.root / "android" / (setup.EXPORT_EVENTS + ".testmap-restore")
        self.assertTrue(temporary.exists())
        # This is a fake-device fixture: simulate separately reviewed recovery.
        temporary.unlink()
        (self.root / "fail-before-mv").unlink()
        (self.root / "fail-temp-cleanup").unlink()
        setup.restore_setup(state)
        self.assertFalse(Path(state["lock"]).exists())
        self.assertFalse((self.root / "android" / setup.EXPORT_EVENTS).exists())

    def apply_cancel(self):
        with patch.object(setup, "android_wait_editor_ready"), patch.object(setup, "_device_clock", return_value={"device_ms": 100000, "offset_min_ms": 10, "offset_max_ms": 20}):
            return setup.apply_setup("editor", platform="android", folder=self.root / "evidence",
                                     marker="exportcancel", serial="fake-serial", export_cancel_run_id="run-1")

    def test_cancel_marker_roundtrip_absence_and_original_bytes(self):
        marker = self.root / "android" / setup.EXPORT_CONTROL
        events = self.root / "android" / setup.EXPORT_EVENTS
        expired = b'{ "mode":"hold-next", "run_id":"old", "fixture_uri":"content://media/external/images/media/9", "expires_at_ms":1 }'
        for original in (None, expired):
            with self.subTest(original_present=original is not None):
                if original is not None: marker.write_bytes(original)
                events.write_bytes(b"old private event bytes\n")
                state = self.apply_cancel()
                payload = json.loads(marker.read_text())
                self.assertEqual({"mode": "hold-next", "run_id": "run-1", "fixture_uri": setup.MEDIA + "/1", "expires_at_ms": 210000}, payload)
                self.assertEqual(b"", events.read_bytes())
                saved = setup.load_setup_backup(Path(state["journal"]))
                self.assertEqual(original, saved["private_backup"][setup.EXPORT_CONTROL])
                rows = [{"run_id": "run-1", "event": name, "timestamp_ms": 100100 + n} for n, name in enumerate(["ready", "entered", "cancelled", "cleared"])]
                events.write_text(json.dumps({"run_id": "other", "private": "must not escape"}) + "\n" + "\n".join(json.dumps(row) for row in rows))
                marker.unlink()  # Product atomically consumes only the current marker.
                setup.restore_setup(state)
                self.assertEqual(original, marker.read_bytes() if marker.exists() else None)
                self.assertEqual(b"old private event bytes\n", events.read_bytes())
                public = json.loads((self.root / "evidence/export-control-events.json").read_text())
                self.assertEqual(rows, public["events"])
                self.assertTrue(public["marker_absent"])
                self.assertNotIn("must not escape", json.dumps(public))
                self.assertFalse(Path(state["lock"]).exists())
                marker.unlink(missing_ok=True)

    def test_cancel_refuses_active_control_without_stopping_app(self):
        marker = self.root / "android" / setup.EXPORT_CONTROL
        for payload in (b"unrecognised", json.dumps({"mode": "hold-next", "run_id": "another-run", "fixture_uri": setup.MEDIA + "/9", "expires_at_ms": 200000}).encode()):
            marker.write_bytes(payload)
            with self.assertRaisesRegex(ValueError, "Existing active or unrecognised"):
                self.apply_cancel()
            self.assertEqual(payload, marker.read_bytes())
            self.assertNotIn("force-stop", (self.root / "calls.jsonl").read_text())
            self.assertFalse(list((self.root / "locks").glob("*.json")))

    def test_cancel_partial_arm_failure_and_stop_restore_original_events(self):
        events = self.root / "android" / setup.EXPORT_EVENTS
        original = b"prior private events"
        events.write_bytes(original)
        write = setup.write_private
        def fail_control(serial, path, data, **kwargs):
            if path == setup.EXPORT_CONTROL: raise ValueError("arm interrupted")
            return write(serial, path, data, **kwargs)
        with patch.object(setup, "write_private", side_effect=fail_control):
            with self.assertRaisesRegex(ValueError, "arm interrupted"): self.apply_cancel()
        self.assertEqual(original, events.read_bytes())
        self.assertFalse((self.root / "android" / setup.EXPORT_CONTROL).exists())
        arm = setup._arm_export_control
        def stop_after_arm(state):
            arm(state)
            raise InterruptedError("stopped after arm")
        with patch.object(setup, "_arm_export_control", side_effect=stop_after_arm):
            with self.assertRaises(InterruptedError): self.apply_cancel()
        self.assertEqual(original, events.read_bytes())
        self.assertFalse((self.root / "android" / setup.EXPORT_CONTROL).exists())
        self.assertFalse(list((self.root / "locks").glob("*.json")))

    def test_cancel_missing_backup_keys_rejected_before_any_device_access(self):
        state = self.apply_cancel()
        journal = Path(state["journal"])
        original = journal.read_text()
        for name in (*setup.ANDROID_CONFIG, *setup.EXPORT_CONTROL_PATHS):
            modified = json.loads(original)
            del modified["private_backup"][name]
            journal.write_text(json.dumps(modified))
            calls = (self.root / "calls.jsonl").read_text()
            with self.assertRaisesRegex(ValueError, "missing preferences"):
                setup.load_setup_backup(journal)
            self.assertEqual(calls, (self.root / "calls.jsonl").read_text())
        journal.write_text(original)
        setup.restore_setup(state)

    def test_cancel_restore_failure_retains_original_control_backup(self):
        events = self.root / "android" / setup.EXPORT_EVENTS
        events.write_bytes(b"original events")
        state = self.apply_cancel()
        (self.root / "fail-restore").touch()
        with self.assertRaises(setup.SetupRestoreError): setup.restore_setup(state)
        self.assertTrue(Path(state["lock"]).exists())
        self.assertEqual(b"original events", setup.load_setup_backup(Path(state["journal"]))["private_backup"][setup.EXPORT_EVENTS])
        (self.root / "fail-restore").unlink()
        setup.restore_setup(setup.load_setup_backup(Path(state["journal"])))
        self.assertFalse(Path(state["lock"]).exists())

    def test_cancel_scope_and_non_cancel_setup_do_not_arm(self):
        with self.assertRaisesRegex(ValueError, "restricted"):
            setup.apply_setup("home", platform="android", folder=self.root / "evidence", marker="exportcancel", serial="fake-serial", export_cancel_run_id="run-1")
        marker = self.root / "android" / setup.EXPORT_CONTROL
        marker.write_bytes(b"unrelated control")
        state = self.apply()
        self.assertNotIn("export_control", state)
        self.assertNotIn(setup.EXPORT_CONTROL, state["private_backup"])
        setup.restore_setup(state)
        self.assertEqual(b"unrelated control", marker.read_bytes())

    def test_android_roundtrip_binary_absent_crash_and_unique_media(self):
        original = b'\x00\xffprivate prefs\n'
        path = self.root / 'android' / setup.ANDROID_CONFIG[0]
        path.write_bytes(original)
        crash = self.root / 'android' / setup.CRASH_PREF
        crash.write_bytes(b'<map><string name="user">keep</string></map>')
        state = self.apply(kind='crash')
        self.assertFalse(path.exists())
        self.assertIn(b'crash_count', crash.read_bytes())
        saved = setup.load_setup_backup(Path(state['journal']))
        self.assertEqual(original, saved['private_backup'][setup.ANDROID_CONFIG[0]])
        self.assertIsNone(saved['private_backup'][setup.ANDROID_CONFIG[1]])
        (self.root / 'android' / setup.ANDROID_CONFIG[1]).write_bytes(b'created during test')
        fixture = self.root / 'sdcard' / setup.FIXTURE_FOLDER / Path(state['fixtures']['A']).name
        untouched = fixture.parent / 'user.png'
        untouched.write_bytes(b'user photo')
        setup.restore_setup(state)
        self.assertEqual(original, path.read_bytes())
        self.assertFalse((self.root / 'android' / setup.ANDROID_CONFIG[1]).exists())
        self.assertEqual(b'<map><string name="user">keep</string></map>', crash.read_bytes())
        self.assertFalse((self.root / 'android' / (setup.CRASH_PREF + '.bak')).exists())
        self.assertFalse(fixture.exists())
        self.assertEqual(b'user photo', untouched.read_bytes())
        self.assertFalse(Path(state['lock']).exists())
        self.assertEqual('restored', json.loads(Path(state['journal']).read_text())['phase'])
        second = self.apply()
        self.assertNotEqual(state['marker'], second['marker'])
        setup.restore_setup(second)

    def test_android_share_intent_grants_the_same_stream_uri(self):
        with patch.object(setup, "adb_shell") as shell:
            setup.android_share_in("test-device", "123")
        serial, *args = shell.call_args.args
        self.assertEqual("test-device", serial)
        uri = setup.MEDIA + "/123"
        self.assertEqual(uri, args[args.index("-d") + 1])
        self.assertEqual(["android.intent.extra.STREAM", uri], args[args.index("--eu") + 1:args.index("--eu") + 3])
        self.assertEqual("android.intent.action.SEND", args[args.index("-a") + 1])
        self.assertIn("--grant-read-uri-permission", args)
        self.assertNotIn("ewm_legacy_editor", args)
        self.assertEqual("1", args[args.index("-f") + 1])

    def test_partial_setup_failure_restores_and_backup_failure_never_deletes(self):
        path = self.root / 'android' / setup.ANDROID_CONFIG[0]
        path.write_bytes(b'original')
        (self.root / 'fail-start').touch()
        with self.assertRaisesRegex(ValueError, 'start failure'):
            self.apply()
        self.assertEqual(b'original', path.read_bytes())
        (self.root / 'fail-start').unlink()
        (self.root / 'fail-read').touch()
        with self.assertRaisesRegex(ValueError, 'backup read failure'):
            self.apply()
        self.assertEqual(b'original', path.read_bytes())
        self.assertFalse(list((self.root / 'locks').glob('*.json')))

    def test_failed_restore_retains_backup_and_blocks_following_setup(self):
        path = self.root / 'android' / setup.ANDROID_CONFIG[0]
        path.write_bytes(b'original')
        state = self.apply()
        (self.root / 'fail-restore').touch()
        with self.assertRaisesRegex(setup.SetupRestoreError, 'restore failure'):
            setup.restore_setup(state)
        self.assertTrue(Path(state['lock']).exists())
        with self.assertRaisesRegex(ValueError, 'Unfinished setup'):
            self.apply()
        self.assertEqual(b'original', setup.load_setup_backup(Path(state['journal']))['private_backup'][setup.ANDROID_CONFIG[0]])
        (self.root / 'fail-restore').unlink()
        setup.restore_setup(setup.load_setup_backup(Path(state['journal'])))
        self.assertEqual(b'original', path.read_bytes())

    def test_mandatory_delete_uses_remaining_restore_budget_and_timeout_retains_lease(self):
        path = self.root / 'android' / setup.ANDROID_CONFIG[0]
        path.write_bytes(b'original before slow delete')
        delay = self.root / 'delete-delay'
        delay.write_text('2.2')  # A valid provider operation longer than the old 2s cap.
        state = self.apply()
        setup.restore_setup(state)
        self.assertTrue((self.root / 'delete-started').is_file())
        self.assertEqual(b'original before slow delete', path.read_bytes())
        self.assertEqual('restored', setup.load_setup_backup(Path(state['journal']))['phase'])
        self.assertFalse(Path(state['lock']).exists())
        self.assertFalse(list((self.root / 'sdcard' / setup.FIXTURE_FOLDER).glob('*')))
        self.assertFalse(list(self.root.rglob('*.testmap-restore')))
        self.assertFalse(list((self.root / 'evidence').glob('*.tmp')))

        (self.root / 'delete-started').unlink()
        delay.write_text('30')
        state = self.apply()
        started = time.monotonic()
        with patch.object(setup, 'RESTORE_BUDGET_S', 4):
            with self.assertRaises(setup.SetupRestoreError):
                setup.restore_setup(state)
        self.assertLess(time.monotonic() - started, 6)
        self.assertTrue((self.root / 'delete-started').is_file())
        retained = setup.load_setup_backup(Path(state['journal']))
        self.assertEqual('restoring', retained['phase'])
        self.assertTrue(retained['restore_errors'])
        self.assertTrue(Path(state['lock']).exists())
        self.assertEqual(b'original before slow delete', path.read_bytes())
        with self.assertRaisesRegex(ValueError, 'Unfinished setup'):
            self.apply()
        delay.unlink()
        setup.restore_setup(retained)  # Explicit reviewed recovery can finish.
        self.assertFalse(Path(state['lock']).exists())

    def test_failed_write_temp_cleanup_keeps_its_short_subdeadline(self):
        path = self.root / 'android' / setup.ANDROID_CONFIG[0]
        path.write_bytes(b'original saved in journal')
        state = self.apply()
        (self.root / 'fail-before-mv').touch()
        (self.root / 'delay-temp-cleanup').touch()
        with self.assertRaisesRegex(setup.SetupRestoreError, 'temporary cleanup failed'):
            setup.restore_setup(state)
        self.assertTrue((self.root / 'temp-cleanup-started').is_file())
        self.assertTrue(Path(str(path) + '.testmap-restore').exists())
        self.assertTrue(Path(state['lock']).exists())
        retained = setup.load_setup_backup(Path(state['journal']))
        self.assertEqual('restoring', retained['phase'])
        self.assertEqual(b'original saved in journal', retained['private_backup'][setup.ANDROID_CONFIG[0]])
        with self.assertRaisesRegex(ValueError, 'Unfinished setup'):
            self.apply()

    def test_ios_roundtrip_preserves_tmp_saved_state_and_permissions(self):
        path = self.root / 'ios' / setup.IOS_CONFIG[0]
        path.write_bytes(b'original iOS prefs')
        leftovers = [self.root / 'ios/tmp/ewm_src_original.png', self.root / 'ios/Library/Saved Application State/state']
        for item in leftovers:
            item.parent.mkdir(parents=True, exist_ok=True)
            item.write_bytes(b'keep')
        case = agent.agent_device_cases_by_id()['ios-library-read-upsell']
        self.assertEqual('home', case['setup'])
        self.assertTrue(case['supported']['ios'])
        self.assertFalse(case['supported']['android'])
        state = self.apply('ios', case['setup'])
        self.assertFalse(path.exists())
        (self.root / 'ios' / setup.IOS_CONFIG[1]).write_bytes(b'test-created')
        setup.restore_setup(state)
        self.assertEqual(b'original iOS prefs', path.read_bytes())
        self.assertFalse((self.root / 'ios' / setup.IOS_CONFIG[1]).exists())
        for item in leftovers: self.assertEqual(b'keep', item.read_bytes())
        calls = (self.root / 'calls.jsonl').read_text()
        self.assertNotIn('privacy', calls)
        with patch.object(setup, '_claim_setup') as claim:
            with self.assertRaisesRegex(ValueError, 'permission precondition'):
                self.apply('ios', 'ios')
            claim.assert_not_called()
        self.assertEqual(calls, (self.root / 'calls.jsonl').read_text())

    def test_ios_seed_scripts_opt_in_and_exports_wait_for_terminal_results(self):
        import shlex
        seed_scripts = [path for path in (setup.REPO_ROOT / "docs/testing/agent-device/scripts").glob("*@ios.ad")
                        if 'press id="store-seed-editor"' in path.read_text()]
        self.assertTrue(seed_scripts)
        for path in seed_scripts:
            with self.subTest(seed_script=path.name):
                case = agent.agent_device_cases_by_id()[path.name.removesuffix("@ios.ad")]
                self.assertIn(case["setup"], {"editor", "failure"})
                if case["setup"] == "failure":
                    self.assertEqual("export-failure-recovery", path.name.removesuffix("@ios.ad"))
                rows = runner.parse_script(path, "ios")
                launch = next(row for row in rows if row["command"] == "open")
                self.assertEqual(["me.rosuh.easywatermark.ios"], shlex.split(launch["args"]))
                self.assertLess(launch["n"], next(row["n"] for row in rows if row["command"] == "press" and
                                                     row["args"] == 'id="store-seed-editor"'))
        for edge in ("editor-style-then-export", "export-save-success", "export-system-share"):
            with self.subTest(edge=edge):
                rows = runner.parse_script(setup.REPO_ROOT / f"docs/testing/agent-device/scripts/{edge}@ios.ad", "ios")
                counts = next(row for row in rows if row["command"] == "wait" and "sharedComposeExportCounts" in row["args"])
                self.assertIn("Processed 3 · Succeeded 3 · Failed 0", counts["args"])
                terminal = [row for row in rows if row["command"] == "wait" and
                            shlex.split(row["args"]) == ['id="sharedComposeExportPrimary" label="Share" visible', '15000']]
                self.assertEqual(1, len(terminal))
                self.assertLess(counts["n"], terminal[0]["n"])
                if edge == "export-system-share":
                    share = [row for row in rows if row["command"] == "press" and "sharedComposeExportPrimary" in row["args"]]
                    self.assertEqual(2, len(share))
                    self.assertLess(share[0]["n"], counts["n"])
                    self.assertLess(terminal[0]["n"], share[1]["n"])
                    self.assertLess(share[1]["n"], next(row["n"] for row in rows if row["command"] == "wait" and "ActivityListView" in row["args"]))
                else:
                    self.assertLess(terminal[0]["n"], next(row["n"] for row in rows if row["command"] == "close"))

        cancel = runner.parse_script(setup.REPO_ROOT / "docs/testing/agent-device/scripts/export-cancel@ios.ad", "ios")
        # The outcome probe is zero-size and absent from the iOS tree; the export list reads it.
        outcome = [row for row in cancel if row["command"] == "wait" and
                   shlex.split(row["args"]) == ['label="Export cancelled (0 of 1 saved)" visible', '15000']]
        no_share = [row for row in cancel if row["command"] == "wait" and
                    shlex.split(row["args"]) == ['id="sharedComposeExportCounts" label="Processed 1 · Succeeded 0 · Failed 0" visible', '5000']]
        self.assertEqual(1, len(outcome))
        self.assertEqual(1, len(no_share))
        self.assertFalse(any('Export cancelled.' in row["args"] for row in cancel))
        retry = next(row for row in cancel if row["command"] == "press" and
                     row["args"] == 'id="sharedComposeExportRetryFailed"')
        saved = next(row for row in cancel if row["command"] == "wait" and
                     'Processed 1 · Succeeded 1 · Failed 0' in row["args"])
        share = next(row for row in cancel if row["command"] == "wait" and
                     shlex.split(row["args"]) == ['id="sharedComposeExportPrimary" label="Share" visible', '15000'])
        self.assertLess(outcome[0]["n"], no_share[0]["n"])
        self.assertLess(no_share[0]["n"], retry["n"])
        self.assertLess(retry["n"], saved["n"])
        self.assertLess(saved["n"], share["n"])

    def test_ios_library_upsell_script_requires_visible_prompt_before_continue(self):
        import shlex
        case = agent.agent_device_cases_by_id()['ios-library-read-upsell']
        rows = runner.parse_script(setup.REPO_ROOT / case['script']['ios'], 'ios')
        # The flat replay must block on the actual upsell, not skip an absent prompt.
        self.assertTrue(all(row['command'] in {'open', 'wait', 'press', 'close'} for row in rows))
        prompts = [row for row in rows if row['command'] == 'wait'
                   and 'iosLibraryReadUpsellContinue' in row['args']]
        self.assertEqual(1, len(prompts))
        selector, timeout = shlex.split(prompts[0]['args'])
        self.assertEqual('id="iosLibraryReadUpsellContinue" visible', selector)
        self.assertGreater(int(timeout), 0)
        self.assertLessEqual(int(timeout), 20000)
        pick = next(row['n'] for row in rows if row['command'] == 'press'
                    and 'launchPickImageButton' in row['args'])
        continue_press = next(row['n'] for row in rows if row['command'] == 'press'
                              and 'iosLibraryReadUpsellContinue' in row['args'])
        close = next(row['n'] for row in rows if row['command'] == 'close')
        self.assertLess(pick, prompts[0]['n'])
        self.assertLess(prompts[0]['n'], continue_press)
        self.assertLess(continue_press, close)

    def test_runner_stop_after_setup_restores_without_starting_child(self):
        with tempfile.TemporaryDirectory() as folder:
            spec = {'builder': 'agent-device', 'agent_device_output': folder, 'cmd': ['never-spawn']}
            with patch.object(runner, 'maybe_prepare_ios_runner'), patch.object(runner, '_apply_agent_setup', return_value={'backup': True}), patch.object(runner, '_restore_agent_setup') as restore, patch.object(runner.subprocess, 'Popen') as spawn:
                code, _, _ = runner.run_task(spec, io.StringIO(), should_stop=lambda: True)
                self.assertEqual(130, code)
                restore.assert_called_once()
                spawn.assert_not_called()
            with patch.object(runner, 'maybe_prepare_ios_runner'), patch.object(runner, '_apply_agent_setup', return_value={'backup': True}), patch.object(runner, 'restore_setup', side_effect=ValueError('recovery backup: fake.json')):
                with self.assertRaisesRegex(setup.SetupRestoreError, 'fake.json'):
                    runner.run_task(spec, io.StringIO(), should_stop=lambda: True)

    def test_stop_during_setup_command_rolls_back_without_waiting_for_command_timeout(self):
        import threading
        path = self.root / 'android' / setup.ANDROID_CONFIG[0]
        path.write_bytes(b'original before slow setup')
        (self.root / 'hang-start').touch()
        stop_requested = threading.Event()
        hang_reached = threading.Event()
        precondition_failed = threading.Event()
        requested_at = []
        def request_stop():
            deadline = time.monotonic() + 8
            while not (self.root / 'start-waiting').exists() and time.monotonic() < deadline:
                time.sleep(.02)
            if (self.root / 'start-waiting').exists():
                hang_reached.set()
                requested_at.append(time.monotonic())
                stop_requested.set()
            else:
                precondition_failed.set()
        def should_stop():
            if precondition_failed.is_set():
                raise AssertionError('fake am start hang was not reached within 8s')
            return stop_requested.is_set()
        worker = threading.Thread(target=request_stop)
        worker.start()
        try:
            with self.assertRaises(InterruptedError):
                try:
                    setup.apply_setup('home', platform='android', folder=self.root / 'evidence', marker='stop', serial='fake-serial', should_stop=should_stop)
                finally:
                    ended_at = time.monotonic()  # Includes rollback; excludes the subsequent join.
        finally:
            worker.join(timeout=10)
        self.assertFalse(worker.is_alive())
        self.assertTrue(hang_reached.is_set())
        self.assertFalse(precondition_failed.is_set())
        self.assertEqual(1, len(requested_at))
        # This measures Stop response, not the preceding fixture/setup preparation.
        self.assertLess(ended_at - requested_at[0], 5)
        self.assertEqual(b'original before slow setup', path.read_bytes())
        self.assertFalse(list((self.root / 'locks').glob('*.json')))
        journals = list((self.root / 'evidence').glob('setup-backup-*.json'))
        self.assertEqual(1, len(journals))
        restored = setup.load_setup_backup(journals[0])
        self.assertEqual('restored', restored['phase'])
        self.assertFalse(restored.get('restore_errors'))
        self.assertFalse(list(self.root.rglob('*.testmap-restore')))
        self.assertFalse(list((self.root / 'evidence').glob('*.tmp')))

    def test_reviewed_backup_rejects_unrelated_paths_before_device_access(self):
        state = self.apply()
        journal = Path(state['journal'])
        original = journal.read_text()
        for key, value in [('platform', 'other'), ('serial', 'invalid serial'), ('private_backup', {'/outside': 'eA=='}), ('lock', '/private/tmp/unrelated-lock.json')]:
            modified = json.loads(original)
            modified[key] = value
            journal.write_text(json.dumps(modified))
            calls = (self.root / 'calls.jsonl').read_text()
            with self.assertRaises(ValueError):
                setup.load_setup_backup(journal)
            self.assertEqual(calls, (self.root / 'calls.jsonl').read_text())
        journal.write_text(original)
        setup.restore_setup(state)

    def test_cleanup_failure_wins_over_other_stopped_tasks(self):
        rec = {'state': 'running', 'tasks': [{'state': 'failed', 'setup_restore_failed': True}, {'state': 'stopped'}]}
        with patch.object(runner, 'write_record'):
            runner.finalize_record(rec)
        self.assertEqual('failed', rec['state'])
        self.assertNotEqual(0, runner.cli_exit_code(rec))

    def test_signal_cleanup_and_hard_kill_recovery_lock(self):
        path = self.root / 'android' / setup.ANDROID_CONFIG[0]
        path.write_bytes(b'original across signals')
        code = """
import os, pathlib, signal, sys, time
import testmap_setup as setup
root = pathlib.Path(os.environ['FAKE_DEVICE_ROOT'])
setup.adb_bin = lambda: str(root / 'tools/adb')
setup.SETUP_BACKUPS = root / 'locks'
def fixtures(folder, marker, *, keys=None):
    path = pathlib.Path(folder) / ('ewm-suite-' + marker + '-A.png')
    path.write_bytes(b'fixture')
    return {'A': path}
setup.make_fixtures = fixtures
def stop(signum, frame): raise SystemExit(0)
signal.signal(signal.SIGTERM, stop)
state = setup.apply_setup('home', platform='android', folder=root / 'evidence', marker='signal', serial='fake-serial')
try:
    print(state['journal'], flush=True)
    while True: time.sleep(1)
finally:
    setup.restore_setup(state)
"""
        env = dict(os.environ, PYTHONPATH=str(Path(setup.__file__).parent))
        for hard in (False, True):
            proc = subprocess.Popen([sys.executable, '-c', code], env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, start_new_session=True)
            try:
                import select
                ready, _, _ = select.select([proc.stdout], [], [], 10)
                self.assertTrue(ready, 'fake setup did not reach the prepared boundary')
                journal = proc.stdout.readline().strip()
                self.assertTrue(journal)
                self.assertFalse(path.exists())
                proc.send_signal(signal.SIGKILL if hard else signal.SIGTERM)
                _, err = proc.communicate(timeout=10)
                if hard:
                    with self.assertRaisesRegex(ValueError, 'Unfinished setup'):
                        self.apply()
                    setup.restore_setup(setup.load_setup_backup(Path(journal)))
                else:
                    self.assertEqual(0, proc.returncode, err)
                self.assertEqual(b'original across signals', path.read_bytes())
            finally:
                if proc.poll() is None: proc.kill()
                proc.communicate(timeout=5)

    def test_runner_restore_failure_is_not_a_successful_run(self):
        with tempfile.TemporaryDirectory() as folder:
            script = Path(folder) / 'case.json'
            script.write_text('[]')
            spec = {'builder': 'agent-device', 'edge_id': 'test', 'agent_device_output': folder, 'cmd': ['fake']}
            with patch.object(runner, 'maybe_prepare_ios_runner'), patch.object(runner, '_apply_agent_setup', return_value={'backup': True}), patch.object(runner, '_script_from_cmd', return_value=script), patch.object(runner, 'parse_script', return_value=[{'n': 1}]), patch.object(runner, '_run_batched_steps', return_value=0), patch.object(runner, 'release_agent_session'), patch.object(runner, 'restore_setup', side_effect=ValueError('recovery backup: fake.json')):
                with self.assertRaisesRegex(setup.SetupRestoreError, 'fake.json'):
                    runner.run_task(spec, io.StringIO())


class CancelGateEvidenceChecks(unittest.TestCase):
    def setUp(self):
        self.make_evidence()

    def make_evidence(self, platform="android", edge="export-cancel"):
        from datetime import datetime, timezone
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.output = self.root / "sdk"
        self.output.mkdir()
        self.evidence = self.root / "run-1"
        self.source = self.root / "cancel.ad"
        self.source.write_text((Path(runner.REPO_ROOT) / f"docs/testing/agent-device/scripts/{edge}@{platform}.ad").read_text())
        rows = runner.parse_script(self.source, platform)
        self.derived = self.evidence / "scripts/cancel.ad"
        manifest = runner.materialize_evidence_script(self.source, self.evidence, self.derived, {r["n"]: f"step-{r['n']}.png" for r in rows})
        self.spec = {"edge_id": edge, "agent_platform": platform, "agent_device_output": str(self.output), "step_evidence_root": str(self.evidence), "step_evidence_manifest": str(self.derived.with_suffix(".mapping.json"))}
        self.base = 1700000000000
        self.timeline = []
        for m in manifest["mapping"]:
            screenshot = m["kind"] == "screenshot"
            if screenshot:
                Path(m["path"]).parent.mkdir(parents=True, exist_ok=True)
                setup.write_png(Path(m["path"]), 2, 2, lambda y: bytes((10, 20, 30)) * 2)
            for kind, delta in [("replay_action_start", 550 if screenshot else 0), ("replay_action_stop", 600 if screenshot else 500)]:
                stamp = self.base + m["step"] * 1000 + delta
                self.timeline.append({"type": kind, "step": m["replay_step"], "command": "screenshot" if screenshot else m["command"], "ok": True, "ts": datetime.fromtimestamp(stamp / 1000, timezone.utc).isoformat(), "replayPath": str(self.derived)})
        self.control = {"mode": "hold-next", "run_id": "run-1", "fixture_uri": setup.MEDIA + "/1", "marker_absent": True, "clock": {"device_ms": self.base + 2000, "offset_min_ms": 1990, "offset_max_ms": 2010, "host_wall_ms": self.base, "host_monotonic_ms": 100000}, "clock_end": {"device_ms": self.base + 22000, "offset_min_ms": 1995, "offset_max_ms": 2015, "host_wall_ms": self.base + 20000, "host_monotonic_ms": 120000}, "expires_at_ms": self.base + 110000,
                        "events": [{"run_id": "run-1", "event": event, "timestamp_ms": self.base + when + 2000} for event, when in [("ready", 1800), ("entered", 2000), ("cancelled", 6100), ("cleared", 6200)]]}
        if platform == "ios":
            failure = edge == "export-failure-recovery"
            press = next(row["n"] for row in rows if row["command"] == "press" and
                         ("sharedComposeExportPrimary" if failure else "sharedComposeExportCancel") in row["args"])
            self.control.update(mode="fail-next" if failure else "hold-next", fixture_id="testmap-export-fixture",
                                fixture_sha256="a"*64, fixture_matches=True)
            for name, elapsed in (("clock",0),("clock_end",60000)):
                host = self.base + elapsed
                mono = 100000 + elapsed
                self.control[name] = {"device_ms":host+2005,"offset_min_ms":1998,"offset_max_ms":2002,
                    "host_wall_ms":host,"host_monotonic_ms":mono,"scope":"simulator-only-shared-posix-monotonic",
                    "host_pair_before":[mono,host,mono],"device_pair":[mono+5,host+2005,mono+5],
                    "host_pair_after":[mono+10,host+10,mono+10]}
            phases = [("ready", press*1000+100), ("entered",press*1000+120), ("failed",press*1000+200), ("cleared",press*1000+250)] if failure else [
                ("ready",press*1000-300), ("entered",press*1000-200), ("cancelled",press*1000+100), ("cleared",press*1000+200)]
            self.control["events"] = [{"run_id":"run-1", "event":event, "timestamp_ms":self.base+when+2000} for event,when in phases]
        self.write_evidence()

    def test_ios_cancel_and_failure_require_current_fixture_events_and_real_retry(self):
        for edge in ("export-cancel", "export-failure-recovery"):
            self.make_evidence("ios", edge)
            verdict = runner._cancel_gate_evidence(self.spec, 0)
            self.assertEqual("evidence_complete", verdict["status"])
            self.assertEqual("evidence_complete", verdict["retry_status"])
            self.assertEqual("pending_independent_device_evidence", verdict["photos_status"])
            original = json.dumps(self.control)
            for change in (lambda c:c.update(fixture_matches=False), lambda c:c.update(marker_absent=False),
                           lambda c:c["events"][2].update(event="watchdog"), lambda c:c["events"][0].update(run_id="old"),
                           lambda c:c["events"].append(c["events"][-1]), lambda c:c.update(mode="wrong"),
                           lambda c:c["clock"].pop("scope"), lambda c:c["clock_end"].pop("device_pair"),
                           lambda c:c["clock"].update(offset_min_ms=2000,offset_max_ms=2001),
                           lambda c:c["clock"]["device_pair"].__setitem__(0,1),
                           lambda c:c["clock"]["host_pair_before"].__setitem__(0,True),
                           lambda c:c["clock_end"].update(device_ms=123),
                           lambda c:c["clock_end"]["host_pair_after"].__setitem__(1,self.base+70000)) :
                self.control=json.loads(original); change(self.control); self.write_evidence()
                self.assertEqual("incomplete",runner._cancel_gate_evidence(self.spec,0)["status"])
            self.control=json.loads(original); self.write_evidence()
            timeline=list(self.timeline)
            for event in timeline:
                if event["type"] != "replay_action_stop": continue
                self.timeline=[row for row in timeline if row is not event]; self.write_evidence()
                self.assertEqual("incomplete",runner._cancel_gate_evidence(self.spec,0)["status"])
            self.timeline=timeline; self.write_evidence()
            first=self.evidence/"steps/step-1.png"
            first.write_bytes(first.read_bytes()[:8])
            self.assertEqual("incomplete",runner._cancel_gate_evidence(self.spec,0)["status"])

    def test_ios_clock_one_ms_floor_gap_is_accepted_but_two_ms_is_rejected(self):
        self.make_evidence("ios", "export-cancel")
        clock = self.control["clock"]
        # Translated from final run 20261017T093314 r1: wall elapsed 879 ms
        # while shared POSIX monotonic elapsed 878 ms, yielding a 1 ms gap.
        clock["host_pair_before"] = [100000, self.base, 100000]
        clock["device_pair"] = [100005, self.base + 2005, 100005]
        clock["host_pair_after"] = [100010, self.base + 11, 100010]
        clock["offset_min_ms"], clock["offset_max_ms"] = 1998, 2001
        self.write_evidence()
        self.assertEqual("evidence_complete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        # A 2 ms gap remains invalid, even when its declared offset matches
        # the bounds calculated from the raw pairs.
        clock["host_pair_after"][1] = self.base + 12
        clock["offset_max_ms"] = 2000
        self.write_evidence()
        verdict = runner._cancel_gate_evidence(self.spec, 0)
        self.assertEqual("incomplete", verdict["status"])
        self.assertEqual("iOS clock bounds do not match their raw pairs", verdict["reason"])

    def write_evidence(self):
        (self.output / "export-control-events.json").write_text(json.dumps(self.control))
        (self.output / "replay-timing.ndjson").write_text("\n".join(json.dumps(e) for e in self.timeline))

    def test_real_cancel_actions_and_bounded_event_order_are_required(self):
        self.assertEqual("evidence_complete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        original = json.dumps(self.control)
        changes = [lambda c: c["events"].pop(),
                   lambda c: c["events"][2].update(event="watchdog"),
                   lambda c: c["events"][2].update(timestamp_ms=self.base + 5000),
                   lambda c: c["events"][1].update(timestamp_ms=self.base + 8100),
                   lambda c: c["events"][2].update(timestamp_ms=self.base + 8700),
                   lambda c: c["events"][3].update(timestamp_ms=self.base + 9800),
                   lambda c: c["events"][0].update(run_id="old"),
                   lambda c: c["events"][0].update(private="forbidden"),
                   lambda c: c.update(capture_error="missing"),
                   lambda c: c.update(expires_at_ms=self.base),
                   lambda c: c["clock"].update(offset_max_ms=10000),
                   lambda c: c["clock_end"].update(offset_min_ms=7000, offset_max_ms=7020),
                   lambda c: c.pop("clock_end"),
                   lambda c: c["clock_end"].update(host_wall_ms=self.base + 25000),
                   lambda c: c.update(marker_absent=False),
                   lambda c: c.pop("marker_absent"),
                   lambda c: c["events"].append({"run_id": "run-1", "event": "entered", "timestamp_ms": self.base + 15000})]
        for change in changes:
            self.control = json.loads(original)
            change(self.control)
            self.write_evidence()
            self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        self.control = json.loads(original)
        self.write_evidence()
        self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 130)["status"])
        self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 1)["status"])

    def test_process_zero_without_real_press_or_assertions_never_turns_green(self):
        original = json.dumps(self.timeline)
        # Original steps 6/7/8/9 are actual press, cancelled, no Share, no gallery.
        for replay_step in (11, 13, 15, 17):
            self.timeline = json.loads(original)
            next(e for e in self.timeline if e["step"] == replay_step and e["type"] == "replay_action_stop")["ok"] = False
            self.write_evidence()
            extra = {"agent_device_state": "review_required", "layers": {"business": "review_required"}, "cases": []}
            with patch.object(runner, "_ingest_agent_device_result", return_value=extra):
                verdict = runner.ingest_agent_device_result(self.spec, 0)
            self.assertEqual("uncovered", verdict["agent_device_state"])
            self.assertEqual("failed", verdict["layers"]["business"])
            self.assertFalse(verdict["layers"]["green_from_process_zero"])
        self.timeline = json.loads(original)
        self.write_evidence()
        (self.evidence / "steps/step-6.png").unlink()
        self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])

    def test_truncated_and_corrupt_pngs_cannot_satisfy_cancel_evidence(self):
        shot = self.evidence / "steps/step-6.png"
        original = shot.read_bytes()
        for invalid in (original[:8], original[:-1], original[:-12], original[:48] + bytes([original[48] ^ 1]) + original[49:]):
            shot.write_bytes(invalid)
            self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        shot.write_bytes(original)
        self.assertEqual("evidence_complete", runner._cancel_gate_evidence(self.spec, 0)["status"])

    def test_retry_missing_actions_and_wrong_order_never_complete_evidence(self):
        original = json.dumps(self.timeline)
        self.assertEqual("evidence_complete", runner._cancel_gate_evidence(self.spec, 0)["retry_status"])
        for replay_step in (21, 23, 25, 27):  # Retry press, exact counts, Share, gallery.
            self.timeline = [e for e in json.loads(original) if not (e["step"] == replay_step and e["type"] == "replay_action_stop")]
            self.write_evidence()
            self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["retry_status"])
        self.timeline = json.loads(original)
        # Move the retry press before the original no-gallery assertion completes.
        earlier = next(e["ts"] for e in self.timeline if e["step"] == 17 and e["type"] == "replay_action_start")
        next(e for e in self.timeline if e["step"] == 21 and e["type"] == "replay_action_start")["ts"] = earlier
        self.write_evidence()
        self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["retry_status"])
        self.timeline = json.loads(original)
        self.write_evidence()
        (self.evidence / "steps/step-14.png").unlink()
        self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["retry_status"])

    def test_all_screenshots_need_start_and_must_precede_the_next_action(self):
        original = json.dumps(self.timeline)
        # Both an ordinary startup shot and the cancellation endpoint need starts.
        for replay_step in (2, 14):
            self.timeline = [e for e in json.loads(original) if not (e["step"] == replay_step and e["type"] == "replay_action_start")]
            self.write_evidence()
            self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        # A valid PNG captured at the Retry success endpoint is not a cancel shot.
        self.timeline = json.loads(original)
        late = next(e["ts"] for e in self.timeline if e["step"] == 24 and e["type"] == "replay_action_stop")
        for event in self.timeline:
            if event["step"] == 14: event["ts"] = late
        self.write_evidence()
        self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        # Capture may neither start before its action ends nor finish before start.
        for event_type, boundary_step, boundary_type in [("replay_action_start", 13, "replay_action_start"), ("replay_action_stop", 13, "replay_action_stop")]:
            self.timeline = json.loads(original)
            boundary = next(e["ts"] for e in self.timeline if e["step"] == boundary_step and e["type"] == boundary_type)
            next(e for e in self.timeline if e["step"] == 14 and e["type"] == event_type)["ts"] = boundary
            self.write_evidence()
            self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])

    def test_non_business_png_and_close_action_cannot_be_omitted(self):
        shot = self.evidence / "steps/step-2.png"
        original_png = shot.read_bytes()
        shot.unlink()
        self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        shot.write_bytes(original_png[:8])
        self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        shot.write_bytes(original_png)
        original_timing = json.dumps(self.timeline)
        close_step = next(e["step"] for e in self.timeline if e["command"] == "close")
        for event_type in ("replay_action_start", "replay_action_stop"):
            self.timeline = [e for e in json.loads(original_timing) if not (e["step"] == close_step and e["type"] == event_type)]
            self.write_evidence()
            self.assertEqual("incomplete", runner._cancel_gate_evidence(self.spec, 0)["status"])
        self.timeline = json.loads(original_timing)
        self.write_evidence()
        self.assertFalse((self.evidence / "steps/step-15.png").exists())
        self.assertEqual("evidence_complete", runner._cancel_gate_evidence(self.spec, 0)["status"])

    def test_completion_surface_exception_requires_both_stages_and_successful_sdk(self):
        (self.output / "cancel-surface.txt").write_text('{"label":"Share"}')
        task = {"edge_id": "export-cancel", "platform": "android", "state": "review_required", "exit_code": 0,
                "evidence_dir": str(self.output), "export_control": {"status": "evidence_complete", "retry_status": "evidence_complete"},
                "layers": {"execution": "ok", "script_checks": "executed_review_required", "agent_observation": "completed"}}
        runner._mark_cancel_uncovered(task)
        self.assertEqual("review_required", task["state"])
        for change in (lambda t: t["export_control"].pop("retry_status"),
                       lambda t: t["export_control"].update(status="incomplete"),
                       lambda t: t.update(platform="ios"), lambda t: t.update(state="failed"),
                       lambda t: t.update(exit_code=1), lambda t: t["layers"].update(script_checks="failed")):
            candidate = json.loads(json.dumps(task))
            change(candidate)
            runner._mark_cancel_uncovered(candidate)
            self.assertEqual("uncovered", candidate["state"])

    def test_device_clock_rejects_wall_jump_against_monotonic_elapsed(self):
        with patch.object(setup, "adb_shell", return_value="1700000000020000000"), patch.object(setup.time, "time_ns", side_effect=[1700000000000000000, 1700000000200000000]), patch.object(setup.time, "monotonic_ns", side_effect=[1000000000, 1020000000]):
            with self.assertRaisesRegex(ValueError, "bounded device clock"):
                setup._device_clock("fake-device")
        with patch.object(setup, "adb_shell", return_value="1700000000010000000"), patch.object(setup.time, "time_ns", side_effect=[1700000000000000000, 1700000000020000000]), patch.object(setup.time, "monotonic_ns", side_effect=[1000000000, 1020000000]):
            sample = setup._device_clock("fake-device")
            self.assertEqual(1000, sample["host_monotonic_ms"])
            self.assertEqual(1700000000000, sample["host_wall_ms"])

    def test_ios_control_dispatch_is_limited_to_two_export_edges(self):
        spec = {**self.spec, "agent_platform":"ios", "setup":"editor", "device":{"id":"AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE"}}
        with patch.object(runner,"apply_setup",return_value={"journal":"private.json"}) as apply:
            for edge, mode, kind in (("export-cancel","hold-next","editor"), ("export-failure-recovery","fail-next","failure")):
                spec.update(edge_id=edge,setup=kind)
                runner._apply_agent_setup(spec,io.StringIO())
                self.assertEqual("editor",apply.call_args.args[0])
                self.assertEqual(mode,apply.call_args.kwargs["ios_export_mode"])
                self.assertEqual("run-1",apply.call_args.kwargs["ios_export_run_id"])
                self.assertIn((apply.call_args.kwargs["marker"],mode),{("exportcancel","hold-next"),("exportfailurerec","fail-next")})
            spec.update(edge_id="editor-style-then-export",setup="editor")
            runner._apply_agent_setup(spec,io.StringIO())
            self.assertNotIn("ios_export_mode",apply.call_args.kwargs)
            spec.update(setup="failure")
            apply.reset_mock()
            self.assertIsNone(runner._apply_agent_setup(spec,io.StringIO()))
            apply.assert_not_called()

    def test_gate_is_only_armed_for_android_cancel(self):
        spec = {**self.spec, "setup": "editor", "device": {"id": "fake-device"}}
        with patch.object(runner, "apply_setup", return_value={"journal": "private.json"}) as apply:
            runner._apply_agent_setup(spec, io.StringIO())
            self.assertEqual("run-1", apply.call_args.kwargs["export_cancel_run_id"])
            spec["edge_id"] = "editor-style-then-export"
            runner._apply_agent_setup(spec, io.StringIO())
            self.assertNotIn("export_cancel_run_id", apply.call_args.kwargs)


class AndroidFailureRecoveryChecks(unittest.TestCase):
    """Only local synthetic files and mocked device I/O; never a connected device."""

    def setUp(self):
        import hashlib
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.stack = contextlib.ExitStack()
        self.addCleanup(self.stack.close)
        self.stack.enter_context(patch.object(setup, 'SETUP_BACKUPS', self.root / 'locks'))
        self.marker = 'exportfailurerec-' + 'a' * 32
        self.local = setup.write_png(self.root / f'ewm-suite-{self.marker}-A.png', 2, 2, lambda y: b'\x00\x80\xff' * 2)
        self.valid = self.local.read_bytes()
        self.damaged = f'EWM deliberate source decode failure {self.marker}'.encode()
        self.remote_bytes = self.damaged
        self.state = dict(setup='failure', platform='android', serial='fake-serial', udid=None,
                          marker=self.marker, fixtures={'A': str(self.local)}, display_backup={},
                          private_backup={name: None for name in setup.ANDROID_CONFIG}, source_id='1',
                          damaged_remote=f'/sdcard/{setup.FIXTURE_FOLDER}/{self.local.name}',
                          source_recovery={'run_id': 'run-1', 'status': 'armed', 'size': len(self.valid),
                                           'valid_sha256': hashlib.sha256(self.valid).hexdigest(),
                                           'damaged_sha256': hashlib.sha256(self.damaged).hexdigest()})
        setup._claim_setup(self.state, self.root)
        self.state.update(phase='active', mutated=True)
        setup._save_setup(self.state)
        self.media_id = '1'
        def shell(serial, *args, **kwargs):
            self.assertEqual('fake-serial', serial)
            callback = setup._SETUP_STOP.get()
            if callback and callback(): raise InterruptedError('stopped')
            if args[:2] == ('content', 'query'):
                self.assertIn(f"_id=1 AND _display_name='{self.local.name}'", args[-1])
                return f'Row: 0 _id={self.media_id}'
            self.assertEqual(('sh', '-c'), args[:2])
            return 'regular'
        self.stack.enter_context(patch.object(setup, 'adb_shell', side_effect=shell))
        self.stack.enter_context(patch.object(setup, 'adb', side_effect=lambda *a, **kw: self.remote_bytes))
        def restore(serial, local, remote):
            self.assertEqual(('fake-serial', self.local, self.state['damaged_remote']), (serial, local, remote))
            self.remote_bytes = local.read_bytes()
        self.restore = self.stack.enter_context(patch.object(setup, 'restore_source', side_effect=restore))

    def repair(self, **kwargs):
        return setup.repair_failure_source(self.state, serial='fake-serial', run_id='run-1', **kwargs)

    def test_failure_source_restores_exact_bytes_once_and_preserves_journal(self):
        proof = self.repair()
        self.assertEqual(self.valid, self.remote_bytes)
        self.assertEqual(proof['valid_sha256'], proof['readback_sha256'])
        self.assertEqual('source_restored', setup.load_setup_backup(Path(self.state['journal']))['source_recovery']['status'])
        self.assertTrue(Path(self.state['lock']).is_file())  # Preference rollback still belongs to finally.
        with self.assertRaisesRegex(ValueError, 'one-shot'): self.repair()
        self.restore.assert_called_once()

    def test_failure_source_refuses_identity_drift_or_stop_before_write(self):
        for kind in ('local', 'remote', 'media', 'serial', 'run', 'journal', 'lock', 'stop'):
            with self.subTest(kind=kind):
                self.local.write_bytes(b'changed' if kind == 'local' else self.valid)
                self.remote_bytes = b'foreign bytes' if kind == 'remote' else self.damaged
                self.media_id = '2' if kind == 'media' else '1'
                setup._save_setup(self.state)
                if kind == 'journal':
                    data = json.loads(Path(self.state['journal']).read_text())
                    data['phase'] = 'restored'
                    Path(self.state['journal']).write_text(json.dumps(data))
                Path(self.state['lock']).write_text(json.dumps({'journal': 'other' if kind == 'lock' else self.state['journal']}))
                with self.assertRaises((ValueError, InterruptedError)):
                    setup.repair_failure_source(self.state, serial='other' if kind == 'serial' else 'fake-serial',
                                                run_id='other' if kind == 'run' else 'run-1', should_stop=lambda: kind == 'stop')
                self.restore.assert_not_called()

    def test_failure_source_readback_failure_consumes_repair_and_never_retries(self):
        self.restore.side_effect = lambda *a: None
        with self.assertRaisesRegex(ValueError, 'restored bytes'): self.repair()
        self.assertEqual('restoring_source', setup.load_setup_backup(Path(self.state['journal']))['source_recovery']['status'])
        with self.assertRaisesRegex(ValueError, 'one-shot'): self.repair()
        self.restore.assert_called_once()

    def batch_fixture(self):
        source = runner.REPO_ROOT / 'docs/testing/agent-device/scripts/export-failure-recovery@android.json'
        root = self.root / 'run-1'
        derived = root / 'scripts' / 'failure.json'
        manifest = runner.materialize_evidence_script(source, root, derived, {n: f'step-{n}.png' for n in range(1, 12)})
        evidence = runner.EvidenceEvents(manifest, root, lambda event: None)
        spec = {'edge_id': 'export-failure-recovery', 'agent_platform': 'android',
                'serial': 'fake-serial', 'step_evidence_root': str(root)}
        return spec, manifest, evidence, runner.parse_script(derived, 'android')

    def test_failure_batch_repairs_between_failure_shots_and_real_retry(self):
        for missing_shot, stopped, broken_restore in [(False, False, False), (True, False, False), (False, True, False), (False, False, True)]:
            with self.subTest(missing_shot=missing_shot, stopped=stopped, broken_restore=broken_restore), tempfile.TemporaryDirectory() as folder:
                # A distinct evidence root prevents reuse of a previous step image.
                old_root, self.root = self.root, Path(folder)
                spec, manifest, evidence, rows = self.batch_fixture()
                self.root = old_root
                calls = []
                def run_batch(batch):
                    calls.append(('batch', batch[0]['n'], batch[-1]['n']))
                    for row in batch:
                        if row['command'] == 'screenshot':
                            if missing_shot: continue
                            setup.write_png(Path(row['input']['path']), 2, 2, lambda y: b'\x00\x80\xff' * 2)
                        evidence({'type': 'replay_action_stop', 'step': row['n'], 'command': row['command'], 'ok': True})
                    return 0
                def repair(*args, **kwargs):
                    self.assertEqual(set(range(1, 8)), evidence.evidenced)
                    calls.append(('repair',))
                    if broken_restore: raise ValueError('readback mismatch')
                    return {'run_id': 'run-1'}
                with patch.object(runner, 'repair_failure_source', side_effect=repair):
                    code = runner._run_android_failure_recovery(spec, self.state, manifest, evidence, rows,
                                                               run_batch, lambda: stopped, io.StringIO())
                if missing_shot or stopped or broken_restore:
                    self.assertNotEqual(0, code)
                    self.assertNotIn(('batch', 15, 21), calls)
                    self.assertEqual('unverified', spec['source_recovery']['status'])
                else:
                    self.assertEqual(0, code)
                    self.assertEqual([('batch', 1, 14), ('repair',), ('batch', 15, 21)], calls)
                    self.assertEqual('evidence_complete', spec['source_recovery']['status'])

    def test_failure_sdk_zero_without_repair_or_rollback_is_uncovered(self):
        spec = {'edge_id': 'export-failure-recovery', 'agent_platform': 'android'}
        for control in (None, {'status': 'evidence_complete', 'private_restored': False}):
            spec['source_recovery'] = control
            with patch.object(runner, '_ingest_agent_device_result', return_value={'agent_device_state': 'review_required', 'layers': {}, 'cases': [{}]}):
                extra = runner.ingest_agent_device_result(spec, 0)
            self.assertEqual('uncovered', extra['agent_device_state'])
            self.assertEqual('failed', extra['cases'][0]['status'])

    def test_failure_runner_wires_repair_then_rollback_and_records_evidence(self):
        source = runner.REPO_ROOT / 'docs/testing/agent-device/scripts/export-failure-recovery@android.json'
        output = self.root / 'output'
        spec = {'builder': 'agent-device', 'edge_id': 'export-failure-recovery', 'agent_platform': 'android',
                'serial': 'fake-serial', 'agent_device_output': str(output), 'step_evidence_root': str(self.root / 'run-1'),
                'step_evidence_task': {'edge': 'export-failure-recovery', 'repeat': {'k': 1, 'n': 1}},
                'cmd': ['fake-sdk', 'batch', '--steps-file', str(source), '--platform', 'android', '--serial', 'fake-serial', '--session', 'owned']}
        calls = []
        def batch(cmd, rows, logf, tee_stdout, on_proc, on_step_event, should_stop, platform, env):
            calls.append(('batch', rows[0]['n'], rows[-1]['n']))
            for row in rows:
                if row['command'] == 'screenshot':
                    setup.write_png(Path(row['input']['path']), 2, 2, lambda y: b'\x00\x80\xff' * 2)
                on_step_event(platform, {'type': 'replay_action_stop', 'step': row['n'], 'command': row['command'], 'ok': True})
            return 0
        def repair(*args, **kwargs):
            calls.append(('repair',))
            return self.repair()
        with patch.object(runner, 'maybe_prepare_ios_runner'), patch.object(runner, '_apply_agent_setup', return_value=self.state), \
             patch.object(runner, '_run_batched_steps', side_effect=batch), patch.object(runner, 'repair_failure_source', side_effect=repair), \
             patch.object(runner, '_restore_agent_setup', side_effect=lambda *a: calls.append(('rollback',))), \
             patch.object(runner, 'release_agent_session'), patch.object(runner, '_publish_agent_device_live'), \
             patch.object(runner, '_ingest_agent_device_result', return_value={'agent_device_state': 'review_required', 'cases': [], 'layers': {}}):
            code, _, extra = runner.run_task(spec, io.StringIO())
        self.assertEqual(0, code)
        self.assertEqual([('batch', 1, 14), ('repair',), ('batch', 15, 21), ('rollback',)], calls)
        proof = json.loads((output / 'android-failure-recovery.json').read_text())
        self.assertTrue(proof['private_restored'])
        self.assertEqual('evidence_complete', extra['export_control']['status'])
        self.assertLessEqual(proof['failure_observed_monotonic_ns'], proof['repair']['started_monotonic_ns'])
        self.assertLessEqual(proof['repair']['finished_monotonic_ns'], proof['retry_dispatch_monotonic_ns'])



class AndroidTemplateCrudChecks(unittest.TestCase):
    """Real phase files/PNG mappings; fake SDK responses only, never a device."""

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.source = runner.REPO_ROOT / 'docs/testing/agent-device/scripts/editor-to-template-sheet@android.json'
        self.state = {'setup': 'editor', 'platform': 'android', 'serial': 'owned-serial',
                      'marker': 'editortotemplate-' + 'a' * 32, 'source_id': '123', 'phase': 'active',
                      'journal': str(self.root / 'backup.json'), 'lock': str(self.root / 'lock.json')}
        Path(self.state['lock']).write_text(json.dumps({'journal': self.state['journal']}))
        self.spec = {'builder': 'agent-device', 'edge_id': 'editor-to-template-sheet', 'agent_platform': 'android',
                     'serial': 'owned-serial', 'step_evidence_root': str(self.root / 'run-1'),
                     'agent_device_output': str(self.root / 'output'),
                     'step_evidence_task': {'edge': 'editor-to-template-sheet', 'repeat': {'k': 1, 'n': 1}},
                     'cmd': ['fake-sdk', 'batch', '--steps-file', str(self.source), '--platform', 'android',
                             '--serial', 'owned-serial', '--session', 'owned-session']}
        self.nonce = 'EWM ' + self.state['marker']
        self.exists = self.in_list = self.applied = self.stopped = False
        self.fault = None
        self.calls, self.events, self.restores = [], [], []
        self.stack = contextlib.ExitStack()
        self.addCleanup(self.stack.close)
        self.stack.enter_context(patch.object(setup, 'load_setup_backup', return_value=dict(self.state)))
        self.stack.enter_context(patch.object(runner, '_run_batched_steps', side_effect=self.batch))
        self.stack.enter_context(patch.object(runner, '_apply_agent_setup', return_value=self.state))
        self.stack.enter_context(patch.object(runner, 'maybe_prepare_ios_runner'))
        self.stack.enter_context(patch.object(runner, '_restore_agent_setup', side_effect=lambda state, log: self.restores.append(state)))
        self.release = self.stack.enter_context(patch.object(runner, 'release_agent_session'))
        self.stack.enter_context(patch.object(runner, '_publish_agent_device_live'))
        self.stack.enter_context(patch.object(runner, '_ingest_agent_device_result',
            return_value={'agent_device_state': 'review_required', 'cases': [{}], 'layers': {}}))

    def snapshot(self):
        def node(index, tag='', label=None, parent=10, y=100, kind='android.view.View'):
            result = {'index': index, 'identifier': tag, 'parentIndex': parent, 'type': kind,
                      'rect': {'x': 0, 'y': y, 'width': 300, 'height': 50}, 'hittable': True}
            if label is not None:
                result['label'] = label
            return result
        if self.in_list:
            # The phone editor's expanded template dock: a tagged row holds an apply area named by the text.
            nodes = [node(10, 'editorPanel-templates', parent=None), node(11, 'templateAddButton'), node(12)]
            if self.exists:
                nodes += [node(13, 'templateRow-2', parent=12), node(15, label=self.nonce, parent=13, kind='android.widget.Button'),
                          node(14, 'templateDeleteButton-2', parent=13)]
                if self.fault == 'ambiguous':
                    nodes += [node(16, 'templateRow-3', parent=12, y=125), node(18, label=self.nonce, parent=16, y=125),
                              node(17, 'templateDeleteButton-3', parent=16)]
            y = 150 if self.exists else 100
            nodes += [node(20, 'templateRow-1', parent=12, y=y), node(22, label='Existing user template', parent=20, y=y),
                      node(21, 'templateDeleteButton-1', parent=20)]
            if self.fault == 'prefix' and self.applied:
                nodes[-2]['label'] = 'Concurrent edit'
        else:
            # The Content panel at rest: the text row (one button "Watermark text, <text>") and the list button.
            text = self.nonce if self.applied else 'original text'
            nodes = [node(10, 'watermarkTextContent', parent=None),
                     node(11, label='Watermark text, ' + text, kind='android.widget.Button'),
                     node(12, 'watermarkTextTemplateIcon', parent=None)]
        return {'appBundleId': 'me.rosuh.easywatermark.debug', 'truncated': False,
                'visibility': {'partial': False}, 'snapshotQuality': {'state': 'healthy'}, 'nodes': nodes}

    def batch(self, cmd, rows, log, tee, on_proc, on_event, should_stop, platform, env, deadline_s=420):
        self.assertLessEqual(deadline_s, 20)
        self.assertEqual('owned-serial', runner._cmd_flag(cmd, '--serial'))
        for row in rows:
            command, inp = row['command'], row['input']
            self.calls.append((command, inp))
            on_event(platform, {'type': 'replay_action_start', 'step': row['n'], 'command': command})
            selector = inp.get('target', {}).get('selector', '')
            if command == 'open':
                self.assertTrue(inp['relaunch'])
                self.assertIn('content://media/external_primary/images/media/123', inp['launchArgs'])
                self.in_list = False
                if self.fault == 'derived' and 'add-persist-sdk-' in str(log.secondary.name):
                    derived = Path(log.secondary.name).parent / 'add-persist.json'
                    derived.write_text(derived.read_text() + ' ')
            elif command == 'press':
                if selector == 'id="editorPanel-content-templateList"':
                    self.in_list = True
                elif selector == 'id="editorDockLibraryClose"':
                    self.in_list = False
                elif selector == 'id="editorTypingDone"':
                    self.exists = True
                    if self.fault in {'stop', 'stop-cleanup-fails'}:
                        self.stopped = True
                elif selector == 'label="Use"':
                    # The list stays open after a use (ADR-0043-D10).
                    self.applied = True
                elif selector == 'label="Delete"':
                    if self.fault == 'stop-cleanup-fails':
                        return 1
                    self.exists = False
                elif 'templateDeleteButton-' in selector:
                    self.assertEqual('id="templateDeleteButton-2"', selector)
            elif command == 'fill':
                self.assertEqual(self.nonce, inp['text'])
            elif command == 'screenshot':
                setup.write_png(Path(inp['path']), 2, 2, lambda y: b'\x00\x80\xff' * 2)
            if not (self.fault == 'bad-open' and command == 'open'):
                log.write(json.dumps({'success': True, 'data': {'total': 1, 'executed': 1, 'results': [
                    {'step': 1, 'command': command, 'ok': True, 'data': self.snapshot() if command == 'snapshot' else {}}]}}) + '\n')
            on_event(platform, {'type': 'replay_action_stop', 'step': row['n'], 'command': command, 'ok': True})
        return 0

    def run_case(self):
        return runner.run_task(self.spec, io.StringIO(), on_step_event=lambda p, e: self.events.append(e),
                               should_stop=lambda: self.stopped)

    def test_template_two_immutable_phases_exact_crud_and_global_evidence(self):
        import hashlib
        original = self.source.read_bytes()
        code, _, extra = self.run_case()
        self.assertEqual(0, code)
        proof = extra['template_crud']
        self.assertEqual('evidence_complete', proof['status'])
        self.assertTrue(proof['persisted_after_relaunch'])
        self.assertTrue(proof['applied_exactly'])
        self.assertEqual('verified_deleted', proof['cleanup'])
        self.assertTrue(proof['private_restored'])
        self.assertFalse(self.exists)
        self.assertEqual(original, self.source.read_bytes())
        self.assertEqual(2, len(proof['phases']))
        mapped = []
        for phase in proof['phases']:
            self.assertEqual(hashlib.sha256(Path(phase['source']).read_bytes()).hexdigest(), phase['source_sha256'])
            self.assertEqual(hashlib.sha256(Path(phase['script']).read_bytes()).hexdigest(), phase['script_sha256'])
            self.assertEqual(hashlib.sha256(original).hexdigest(), phase['canonical_source_sha256'])
            mapped.extend(m['step'] for m in phase['mapping'] if m['kind'] == 'action')
        self.assertEqual(list(range(1, 51)), mapped)
        self.assertEqual(47, len([e for e in self.events if e.get('shot')]))
        self.assertEqual('dock', proof['entry'])
        selectors = [v.get('target', {}).get('selector') for c, v in self.calls if c == 'press']
        self.assertLess(selectors.index('id="editorTypingDone"'), selectors.index('label="' + self.nonce + '"'))
        self.assertLess(selectors.index('label="Use"'), selectors.index('id="editorDockLibraryClose"'))
        self.assertLess(selectors.index('id="editorDockLibraryClose"'), selectors.index('id="templateDeleteButton-2"'))
        self.assertEqual(4, len([c for c, _ in self.calls if c == 'open']))
        self.assertEqual([self.state], self.restores)
        self.release.assert_called_once()

    def test_template_ambiguous_nonce_refuses_use_and_delete_but_restores(self):
        self.fault = 'ambiguous'
        code, _, extra = self.run_case()
        self.assertNotEqual(0, code)
        self.assertEqual('failed', extra['template_crud']['cleanup'])
        self.assertFalse(self.applied)
        self.assertFalse(any('templateDeleteButton-' in v.get('target', {}).get('selector', '') for c, v in self.calls))
        self.assertEqual([self.state], self.restores)
        self.release.assert_called_once()

    def test_template_dock_entry_needs_the_text_row_and_the_list_button(self):
        for fault in ('missing-icon', 'duplicate-text'):
            with self.subTest(fault=fault):
                data = self.snapshot()
                if fault == 'missing-icon':
                    data['nodes'] = [n for n in data['nodes'] if n.get('identifier') != 'watermarkTextTemplateIcon']
                else:
                    text = next(n for n in data['nodes'] if n.get('identifier') == 'watermarkTextContent')
                    data['nodes'].append({**text, 'index': 30})
                self.spec['step_evidence_root'] = str(self.root / fault)
                self.calls.clear()
                self.restores.clear()
                self.release.reset_mock()
                with patch.object(self, 'snapshot', return_value=data):
                    code, _, extra = self.run_case()
                self.assertNotEqual(0, code)
                self.assertEqual('unverified', extra['template_crud']['status'])
                self.assertFalse(self.exists)
                self.assertFalse(any(v.get('target', {}).get('selector') == 'id="editorTypingDone"' for _, v in self.calls))
                self.assertEqual([self.state], self.restores)
                self.release.assert_called_once()

    def test_template_stop_cleans_only_owned_record_and_remains_stopped(self):
        self.fault = 'stop'
        code, _, extra = self.run_case()
        self.assertEqual(130, code)
        self.assertEqual('unverified', extra['template_crud']['status'])
        self.assertEqual('verified_deleted', extra['template_crud']['cleanup'])
        self.assertFalse(self.exists)
        self.assertFalse(self.applied)
        self.assertEqual([self.state], self.restores)
        self.release.assert_called_once()

    def test_template_stop_cleanup_failure_is_visible_and_private_restore_still_runs(self):
        self.fault = 'stop-cleanup-fails'
        code, _, extra = self.run_case()
        self.assertEqual(130, code)
        self.assertEqual('failed', extra['template_crud']['cleanup'])
        self.assertTrue(extra['template_crud']['private_restored'])
        self.assertTrue(self.exists)
        self.assertEqual([self.state], self.restores)
        self.release.assert_called_once()

    def test_template_source_hash_guard_prevents_any_sdk_mutation(self):
        with patch.object(runner, '_TEMPLATE_SOURCE_SHA256', 'wrong'):
            code, _, extra = self.run_case()
        self.assertNotEqual(0, code)
        self.assertEqual([], self.calls)
        self.assertIn('source', extra['template_crud']['reason'])
        self.assertEqual([self.state], self.restores)

    def test_template_changed_prefix_does_not_count_absence_as_database_scan(self):
        self.fault = 'prefix'
        code, _, extra = self.run_case()
        self.assertNotEqual(0, code)
        self.assertIn('prefix', extra['template_crud']['reason'])
        self.assertEqual('failed', extra['template_crud']['cleanup'])
        self.assertEqual([self.state], self.restores)

    def test_template_sdk_zero_without_owned_cleanup_is_uncovered(self):
        result = runner.ingest_agent_device_result(self.spec, 0)
        self.assertEqual('uncovered', result['agent_device_state'])
        self.assertEqual('failed', result['cases'][0]['status'])

    def test_template_derived_hash_drift_stops_before_add(self):
        self.fault = 'derived'
        code, _, extra = self.run_case()
        self.assertNotEqual(0, code)
        self.assertIn('derived', extra['template_crud']['reason'])
        self.assertFalse(self.exists)
        self.assertFalse(any(v.get('target', {}).get('selector') == 'id="editorTypingDone"' for _, v in self.calls))
        self.assertEqual([self.state], self.restores)

    def test_template_private_restore_failure_keeps_false_and_still_closes_session(self):
        with patch.object(runner, '_restore_agent_setup', side_effect=setup.SetupRestoreError('synthetic restore failed')):
            with self.assertRaises(setup.SetupRestoreError):
                self.run_case()
        self.release.assert_called_once()
        manifest = next((self.root / 'run-1').glob('scripts/*/template-crud.json'))
        self.assertFalse(json.loads(manifest.read_text())['private_restored'])

    def test_single_batch_response_requires_one_actual_matching_action(self):
        valid = {'success': True, 'data': {'total': 1, 'executed': 1, 'results': [
            {'step': 1, 'command': 'open', 'ok': True, 'data': {'session': 'owned'}}]}}
        self.assertEqual({'session': 'owned'}, runner._single_batch_response(json.dumps(valid), 'open'))
        self.assertTrue(runner._batch_ok('warning\n' + json.dumps(valid), 0, ' Open '))
        self.assertFalse(runner._batch_ok(json.dumps(valid), 1, 'open'))
        invalid = ['', '{broken', 'finished', '{"success":true}',
                   'warning\n{"success":false}', json.dumps(valid) + '\n' + json.dumps(valid)]
        for field, value in [('executed', 0), ('total', 2), ('executed', True)]:
            changed = json.loads(json.dumps(valid))
            changed['data'][field] = value
            invalid.append(json.dumps(changed))
        for field, value in [('command', 'close'), ('ok', False), ('step', 2)]:
            changed = json.loads(json.dumps(valid))
            changed['data']['results'][0][field] = value
            invalid.append(json.dumps(changed))
        for output in invalid:
            with self.subTest(output=output), self.assertRaises(ValueError):
                runner._single_batch_response(output, 'open')
            self.assertFalse(runner._batch_ok(output, 0, 'open'))

    def test_template_zero_exit_without_open_response_cannot_reach_add(self):
        self.fault = 'bad-open'
        code, _, extra = self.run_case()
        self.assertNotEqual(0, code)
        self.assertEqual('unverified', extra['template_crud']['status'])
        self.assertEqual(['open'], [command for command, _ in self.calls])
        self.assertEqual([self.state], self.restores)
        self.release.assert_called_once()

    def test_template_cli_and_console_persist_proof_and_live_manifest_on_failure_and_stop(self):
        for mode in ('cli', 'console'):
            for stopped in (False, True):
                with self.subTest(mode=mode, stopped=stopped):
                    self.exists = self.in_list = self.applied = self.stopped = False
                    self.fault = 'stop-cleanup-fails' if stopped else None
                    task = {'id': 'edge:editor-to-template-sheet@android#agent', 'edge': 'editor-to-template-sheet',
                            'platform': 'android', 'state': 'pending'}
                    rec = {'id': mode + ('-stopped' if stopped else '-complete'), 'state': 'running',
                           'started': '2026-10-10T00:00:00Z', 'tasks': [task]}
                    holder = runner.ActiveRun(rec) if mode == 'cli' else runner.RunManager()
                    if mode == 'console':
                        holder.active = rec
                    def sdk(*args, **kwargs):
                        self.assertIn('template_crud_manifest', task)  # on_spec runs before any SDK action.
                        result = self.batch(*args, **kwargs)
                        if self.stopped:
                            holder.stop_requested = True
                        return result
                    with patch.object(runner, 'RUNS_DIR', self.root / 'records'), \
                         patch.object(runner, 'task_run_spec', return_value=dict(self.spec)), \
                         patch.object(runner, '_ingest_agent_device_result', return_value={
                             'agent_device_state': 'review_required', 'cases': [{}], 'layers': {}}), \
                         patch.object(runner, '_run_batched_steps', side_effect=sdk):
                        if mode == 'cli':
                            runner._execute_task(holder, rec, task, io.StringIO())
                        else:
                            holder._execute_one_task(rec, task, io.StringIO())
                        runner.finalize_record(rec)
                        saved = json.loads((runner.RUNS_DIR / (rec['id'] + '.json')).read_text())['tasks'][0]
                    proof = saved['template_crud']
                    self.assertEqual(self.nonce, proof['nonce'])
                    self.assertEqual('2', proof['row_id'])
                    self.assertTrue(proof['private_restored'])
                    self.assertEqual(proof['manifest'], saved['template_crud_manifest'])
                    self.assertTrue(Path(saved['template_crud_manifest']).is_file())
                    self.assertGreaterEqual(len(proof['phases']), 1)
                    self.assertEqual('stopped' if stopped else 'review_required', saved['state'])
                    self.assertEqual('failed' if stopped else 'verified_deleted', proof['cleanup'])
                    if stopped:
                        self.assertIn('cleanup_reason', proof)

class AndroidClampChecks(unittest.TestCase):
    """Real synthetic fixture pixels and immutable phases; all device calls are fake."""

    def setUp(self):
        from testmap_steps import require_clamp_pixels
        self.Image = require_clamp_pixels()
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        marker = 'editorclampdrag-' + 'b' * 32
        fixtures = setup.make_fixtures(self.root, marker)
        self.state = {'setup': 'home', 'platform': 'android', 'serial': 'owned', 'marker': marker,
                      'source_id': '321', 'phase': 'active', 'fixtures': {k: str(v) for k, v in fixtures.items()},
                      'journal': str(self.root / 'journal.json'), 'lock': str(self.root / 'lock.json')}
        Path(self.state['lock']).write_text(json.dumps({'journal': self.state['journal']}))
        self.source = runner.REPO_ROOT / 'docs/testing/agent-device/scripts/editor-clamp-drag@android.json'
        self.spec = {'builder': 'agent-device', 'edge_id': 'editor-clamp-drag', 'agent_platform': 'android',
                     'serial': 'owned', 'step_evidence_root': str(self.root / 'run'), 'agent_device_output': str(self.root / 'output'),
                     'cmd': ['fake', 'batch', '--steps-file', str(self.source), '--platform', 'android', '--serial', 'owned', '--session', 'owned']}
        self.ids = dict(zip(('A', 'B', 'C', 'icon'), ('321', '322', '323', '324')))
        self.offset, self.text, self.tab = [0, 0], 'original text', 'Content'
        self.fault, self.inline, self.stopped, self.style_snapshots = None, False, False, 0
        self.in_picker, self.selected, self.focus, self.ref_generation, self.pan_done = False, set(), 'A', 0, False
        self.watermark_selected = False
        self.calls, self.events = [], []
        self.stack = contextlib.ExitStack()
        self.addCleanup(self.stack.close)
        self.stack.enter_context(patch.object(setup, 'load_setup_backup', return_value=self.state))
        self.stack.enter_context(patch.object(setup, 'adb_shell', side_effect=self.shell))
        self.stack.enter_context(patch.object(setup, 'adb', side_effect=lambda serial, args, **kw: fixtures[next(k for k,v in self.ids.items() if args[-1].endswith('/' + v))].read_bytes()))
        self.prepare = self.stack.enter_context(patch.object(runner, 'maybe_prepare_ios_runner'))
        self.setup = self.stack.enter_context(patch.object(runner, '_apply_agent_setup', return_value=self.state))
        self.restore = self.stack.enter_context(patch.object(runner, '_restore_agent_setup'))
        self.release = self.stack.enter_context(patch.object(runner, 'release_agent_session'))
        self.stack.enter_context(patch.object(runner, '_publish_agent_device_live'))
        self.stack.enter_context(patch.object(runner, '_run_batched_steps', side_effect=self.batch))

    def shell(self, serial, *args, **kwargs):
        self.assertEqual('owned', serial)
        if args[0] == 'getprop':
            return 'UTC'
        if args[0] == 'pidof':
            return '99' if self.fault == 'new-process' and self.pan_done else '42'
        self.assertEqual(('content', 'query'), args[:2])
        # The split case mirrors a real picker run: all four added at :07, but B/C/icon
        # modified at :08 and shown by Photo Picker under the later second.
        split = self.fault == 'split-time-group'
        raw = '\n'.join(
            f'Row: {i} _id={media_id}, datetaken=NULL, '
            f'date_added={1791589607 if split or i < 2 else 1791589608}, '
            f'date_modified={1791589607 if split and i == 0 else 1791589608}'
            for i, media_id in enumerate(self.ids.values())
        )
        if args[-1].startswith("_display_name="):
            key = next(k for k,v in self.state['fixtures'].items() if Path(v).name in args[-1])
            raw = raw.splitlines()[list(self.ids).index(key)]
        if self.fault == 'date-collision' and not args[-1].startswith("_display_name="):
            raw += '\nRow: 4 _id=999, datetaken=NULL, date_added=1791589608, date_modified=1791589608'
        return raw

    def snapshot(self):
        self.ref_generation += 100
        def node(index, **kwargs):
            return {'index': index, 'parentIndex': 1, 'ref': 'e' + str(self.ref_generation + index),
                    'bundleId': 'me.rosuh.easywatermark.debug', 'visibleToUser': True, **kwargs}
        nodes = [node(1, parentIndex=None)]
        if self.in_picker:
            from datetime import datetime, timezone
            label = 'Photo taken on ' + datetime.fromtimestamp(1791589608, timezone.utc).strftime('%b %d, %Y, %I:%M:%S %p')
            earlier = 'Photo taken on ' + datetime.fromtimestamp(1791589607, timezone.utc).strftime('%b %d, %Y, %I:%M:%S %p')
            nodes += [node(i + 2, label=earlier if self.fault == 'split-time-group' and i == 0 else label,
                           type='android.widget.FrameLayout', hittable=True, selected=k in self.selected,
                           rect={'x': 20 + i * 250, 'y': 100, 'width': 200, 'height': 200}) for i,k in enumerate(self.ids)]
            if self.selected == {'A', 'B'}:
                nodes.append(node(6, label='Add (2)', hittable=True))
        else:
            rect = {'x': 60, 'y': 100, 'width': 960, 'height': 800}
            if self.tab == 'Style':
                self.style_snapshots += 1
                if self.fault == 'stale-ax' and self.style_snapshots == 3:
                    rect['x'] += 1
                if self.fault == 'unstable' and self.style_snapshots == 3:
                    self.offset[0] += 8
                nodes += [node(3, identifier='editorControl-TileMode'),
                          node(4, parentIndex=3, identifier='editorPanel-tile-mode-single', label='Single', type='android.view.View', selected=False)]
            elif self.inline:
                nodes += [node(3, identifier='watermarkTextEditField', type='android.widget.EditText', editable=True, hittable=True, value=self.text)]
            else:
                # UI refresh Content panel: the tagged wrapper holds the one clickable text display.
                nodes += [node(3, identifier='watermarkTextContent'),
                          node(9, parentIndex=3, identifier='editorPanel-content-text', hittable=True),
                          node(4, parentIndex=9, type='android.widget.Button', label='Watermark text, ' + self.text)]
            nodes += [node(2, label='Watermark preview', rect=rect),
                      node(5, rect={'x': 0, 'y': 910, 'width': 1080, 'height': 70})]
            # UI refresh filmstrip: a clickable cell named "Photo N of 2" holds an unclickable square image.
            for i in range(2):
                nodes += [node(i + 6, parentIndex=5, hittable=True, rect={'x': 460 + i * 60, 'y': 920, 'width': 48, 'height': 48}),
                          node(i + 10, parentIndex=i + 6, label='Photo %d of 2' % (i + 1), rect={'x': 460 + i * 60, 'y': 920, 'width': 48, 'height': 48}),
                          node(i + 12, parentIndex=i + 6, label='image', type='android.view.View',
                               rect={'x': 464 + i * 60, 'y': 924, 'width': 40, 'height': 40})]
            if self.fault == 'filmstrip-single-photo':
                nodes=[n for n in nodes if n['index'] not in (7, 11, 13)]
            if self.fault == 'filmstrip-AX-drift' and self.ref_generation//100%2==0:
                rect['x']+=1
            if self.fault == 'duplicate-thumb':
                nodes.append(node(8, parentIndex=7, label='image', type='android.view.View', rect=nodes[-1]['rect']))
        return {'appBundleId': 'me.rosuh.easywatermark.debug', 'truncated': False,
                'visibility': {'partial': False}, 'snapshotQuality': {'state': 'healthy'}, 'nodes': nodes}

    def png(self, path):
        from PIL import ImageDraw, ImageOps
        image = self.Image.new('RGB', (1080, 1000), (20, 20, 20))
        if self.in_picker:
            for i, k in enumerate(self.ids):
                with self.Image.open(self.state['fixtures'][k]) as source:
                    image.paste(ImageOps.fit(source.convert('RGB'), (200, 200)), (20 + i * 250, 100))
        else:
            with self.Image.open(self.state['fixtures'][self.focus]) as source:
                image.paste(source, (60, 180))
            for i,k in enumerate(('A', 'B')):
                with self.Image.open(self.state['fixtures'][k]) as source:
                    image.paste(ImageOps.fit(source.convert('RGB'), (40, 40)), (464 + i * 60, 924))
            if self.tab == 'Style':
                x, y = 565 + self.offset[0], 525 + self.offset[1]
                draw = ImageDraw.Draw(image)
                draw.rectangle((x, y, x + 8, y + 63), fill=(255, 184, 0))
                draw.rectangle((x, y + 55, x + 71, y + 63), fill=(255, 184, 0))
                if self.watermark_selected:
                    # The default dark accent is the fixture's own gold: selection chrome
                    # in that colour must be cleared before glyph pixels are measured.
                    draw.rectangle((x - 12, y - 12, x + 83, y + 75), outline=(255, 184, 0), width=3)
        image.save(path)

    def batch(self, cmd, rows, log, tee, on_proc, on_event, should_stop, platform, env, deadline_s=420):
        self.assertLessEqual(deadline_s, 20)
        for row in rows:
            command, inp = row['command'], row['input']
            self.assertNotIn('__CLAMP_', json.dumps(inp))
            self.assertNotIn('__FILMSTRIP_', json.dumps(inp))
            self.calls.append((command, inp))
            on_event(platform, {'type': 'replay_action_start', 'step': row['n'], 'command': command})
            if command == 'fill':
                self.text = inp['text']
            if command == 'press':
                target = inp['target']
                selector = target.get('selector', '')
                if selector == 'label="Choose images"':
                    self.in_picker = True
                elif selector == 'id="previewSelectionDone"':
                    self.assertTrue(self.watermark_selected, 'Done only clears a real selection')
                    self.watermark_selected = False
                elif target['kind'] == 'point':
                    self.watermark_selected = True
                elif selector in ('id="editorTool-tile"', 'id="editorTool-content"'):
                    # 'Style' names the Tile tool's state here (the old Style tab held tile mode).
                    self.tab = 'Style' if 'tile' in selector else 'Content'
                elif target['kind'] == 'ref':
                    index = int(target['ref'].lstrip('@e')) - self.ref_generation
                    if self.in_picker:
                        if index in (2, 3):
                            self.selected.add('A' if index == 2 else 'B')
                        else:
                            self.assertEqual(6, index, 'Must use latest Add (2) ref')
                            self.assertEqual({'A', 'B'}, self.selected)
                            self.in_picker = False
                    else:
                        self.assertIn(index, (6, 7), 'Must rebind latest filmstrip refs')
                        self.focus = 'A' if index == 6 or self.fault=='filmstrip-B-stuck' else 'B'
                        if index==7 and self.fault=='filmstrip-stop':self.stopped=True
                        if self.pan_done and self.focus == 'A' and self.fault == 'return-reset':
                            self.offset = [0, 0]
            if command == 'gesture':
                self.assertEqual('pan', inp['kind'])
                self.assertFalse(any(isinstance(v, str) for v in inp['origin'].values()))
                self.assertEqual({'A', 'B'}, self.selected)
                self.assertEqual('A', self.focus)
                self.pan_done = True
                if self.fault != 'no-motion':
                    self.offset = [inp['delta']['x'], inp['delta']['y']]
                self.stopped = self.fault == 'stop'
            if command == 'open':
                self.assertNotIn('relaunch', inp)
                if self.fault == 'reopen-reset':
                    self.offset = [0, 0]
            if command == 'screenshot':
                self.png(Path(inp['path']))
            data = self.snapshot() if command == 'snapshot' else {}
            log.write(json.dumps({'success': True, 'data': {'total': 1, 'executed': 1, 'results': [
                {'step': 1, 'command': command, 'ok': True, 'data': data}]}}) + '\n')
            on_event(platform, {'type': 'replay_action_stop', 'step': row['n'], 'ok': True})
        return 0

    def run_case(self):
        return runner.run_task(self.spec, io.StringIO(), should_stop=lambda: self.stopped,
                               on_step_event=lambda platform, event: self.events.append(event))

    def test_theme_selection_outline_is_not_a_gold_glyph(self):
        from PIL import ImageDraw
        from testmap_steps import clamp_pixels, compare_clamp_pixels
        self.tab = 'Style'
        before, after = self.root / 'before.png', self.root / 'after.png'
        self.png(before)
        with self.Image.open(before) as image:
            ImageDraw.Draw(image).rectangle((560, 520, 642, 594), outline=(255, 183, 125), width=2)
            image.save(after)
        rect = {'x': 60, 'y': 100, 'width': 960, 'height': 800}
        a = clamp_pixels(before, rect, Path(self.state['fixtures']['A']))
        b = clamp_pixels(after, rect, Path(self.state['fixtures']['A']))
        self.assertEqual(a['_mask'], b['_mask'])
        self.assertEqual(1.0, compare_clamp_pixels(a, b)['pixel_similarity'])

    def test_gold_accent_selection_chrome_is_cleared_before_measuring(self):
        from testmap_steps import clamp_pixels, compare_clamp_pixels
        self.tab = 'Style'
        before, after = self.root / 'before.png', self.root / 'after.png'
        self.png(before)
        self.watermark_selected = True
        self.png(after)
        rect = {'x': 60, 'y': 100, 'width': 960, 'height': 800}
        a = clamp_pixels(before, rect, Path(self.state['fixtures']['A']))
        b = clamp_pixels(after, rect, Path(self.state['fixtures']['A']))
        # Chrome in the fixture's own gold cannot be told apart by colour.
        with self.assertRaisesRegex(ValueError, 'shape dimensions changed'):
            compare_clamp_pixels(a, b)
        source = json.loads(self.source.read_text())
        pan = next(i for i, a in enumerate(source) if a['command'] == 'gesture')
        self.assertEqual([
            {'command': 'wait', 'input': {'selector': 'id="previewSelectionDone" enabled=true', 'timeoutMs': 10000}},
            {'command': 'press', 'input': {'target': {'kind': 'selector', 'selector': 'id="previewSelectionDone"'}}},
        ], source[pan + 1:pan + 3])
        self.assertEqual('snapshot', source[pan + 4]['command'])

    def test_real_pixels_phases_mapping_and_inline(self):
        import hashlib
        self.inline = True
        code, _, extra = self.run_case()
        self.assertEqual(0, code, extra)
        proof = extra['clamp_drag']
        self.assertEqual('evidence_complete', proof['status'])
        self.assertTrue(proof['private_restored'])
        self.assertEqual([0, 0], proof['same_selection_offset']['shift_px'])
        self.assertEqual([0, 0], proof['session_reopen_observed']['shift_px'])
        self.assertEqual(proof['process_id_before'], proof['process_id_after'])
        self.assertEqual(1791589608, proof['time_second'])
        self.assertEqual(8, len(proof['provider_readbacks']))
        self.assertEqual(8, len(proof['date_queries']))
        mapping = [m for phase in proof['phases'] for m in phase['mapping'] if m['kind'] == 'action']
        self.assertEqual(list(range(1, 74)), [m['step'] for m in mapping])
        self.assertEqual([n for n in range(1, 77) if n not in (28, 29, 32)], [m['source_step'] for m in mapping])
        for phase in proof['phases']:
            self.assertEqual(phase['source_sha256'], hashlib.sha256(Path(phase['source']).read_bytes()).hexdigest())
            self.assertEqual(phase['script_sha256'], hashlib.sha256(Path(phase['script']).read_bytes()).hexdigest())
            self.assertEqual(runner._CLAMP_SOURCE_SHA256, phase['canonical_source_sha256'])
        for binding in proof['ref_bindings']:
            self.assertEqual(binding['snapshot']['sha256'], hashlib.sha256(Path(binding['snapshot']['path']).read_bytes()).hexdigest())
            self.assertEqual(binding['png_bracket']['sha256'], hashlib.sha256(Path(binding['png_bracket']['png']).read_bytes()).hexdigest())
        self.assertEqual(71, len([e for e in self.events if e.get('shot')]))
        selection = next(phase for phase in proof['phases'] if phase['phase'] == 'select-watermark')
        tap = runner.parse_script(Path(selection['source']))[0]
        self.assertEqual('press', tap['command'])
        self.assertEqual(proof['gesture']['origin'], tap['point'])
        pan = next(phase for phase in proof['phases'] if phase['phase'] == 'pan')
        gesture = runner.parse_script(Path(pan['source']))[0]
        self.assertEqual(proof['gesture']['origin'], gesture['point'])
        self.assertEqual('label="Choose images"', next(i['selector'] for c, i in self.calls if c == 'wait' and 'selector' in i))
        self.assertEqual(1, sum(c == 'press' and i.get('target', {}).get('selector') == 'label="Choose images"' for c,i in self.calls))
        self.restore.assert_called_once()
        self.release.assert_called_once()

    def test_builder_cli_console_persist_numeric_pan_and_stop(self):
        for mode, stopped in (('cli', False), ('console', True)):
            with self.subTest(mode=mode):
                self.fault, self.stopped, self.style_snapshots = 'stop' if stopped else None, False, 0
                self.offset, self.tab, self.selected, self.pan_done = [0, 0], 'Content', set(), False
                self.calls.clear()
                self.restore.reset_mock()
                self.release.reset_mock()
                built = runner._agent_device_spec('editor-clamp-drag', 'android', 'owned')
                built['agent_device_output'] = str(self.root / (mode + '-output'))
                task = runner._record_task('edge:editor-clamp-drag@android#agent', built)
                rec = {'id': 'clamp-' + mode, 'state': 'running', 'started': '2026-10-10T00:00:00Z', 'tasks': [task]}
                holder = runner.ActiveRun(rec) if mode == 'cli' else runner.RunManager()
                if mode == 'console':
                    holder.active = rec
                def sdk(*args, **kwargs):
                    self.assertIn('clamp_drag_manifest', task)
                    result = self.batch(*args, **kwargs)
                    if self.stopped:
                        holder.stop_requested = True
                    return result
                with patch.object(runner, 'RUNS_DIR', self.root / 'records'), \
                     patch.object(runner, 'ensure_device_ready', return_value={'id': 'owned', 'platform': 'android'}), \
                     patch.object(runner, 'ensure_pinned_agent_device'), \
                     patch.object(runner, '_ingest_agent_device_result', return_value={
                         'agent_device_state': 'review_required', 'cases': [{}], 'layers': {}}), \
                     patch.object(runner, '_run_batched_steps', side_effect=sdk):
                    if mode == 'cli':
                        runner._execute_task(holder, rec, task, io.StringIO())
                    else:
                        holder._execute_one_task(rec, task, io.StringIO())
                    runner.finalize_record(rec)
                    saved = json.loads((runner.RUNS_DIR / (rec['id'] + '.json')).read_text())['tasks'][0]
                proof = saved['clamp_drag']
                self.assertTrue(proof['private_restored'])
                self.assertEqual(proof['manifest'], saved['clamp_drag_manifest'])
                self.assertEqual('stopped' if stopped else 'review_required', saved['state'])
                self.assertEqual('unverified' if stopped else 'evidence_complete', proof['status'])
                self.assertTrue(any(command == 'gesture' for command, _ in self.calls))
                self.restore.assert_called_once()
                self.release.assert_called_once()

    def test_fail_closed_pixels_ax_identity_and_stop_restore(self):
        for fault in ('date-collision', 'duplicate-thumb', 'no-motion', 'return-reset', 'reopen-reset', 'new-process', 'stale-ax', 'unstable', 'stop'):
            with self.subTest(fault=fault):
                self.fault, self.stopped, self.style_snapshots = fault, False, 0
                self.offset, self.tab, self.selected, self.pan_done = [0, 0], 'Content', set(), False
                self.calls.clear()
                self.restore.reset_mock()
                self.release.reset_mock()
                self.spec['step_evidence_root'] = str(self.root / fault)
                code, _, extra = self.run_case()
                self.assertEqual(130 if fault == 'stop' else 2, code, extra)
                self.assertEqual('unverified', extra['clamp_drag']['status'])
                self.assertTrue(extra['clamp_drag']['private_restored'])
                if fault in ('date-collision', 'duplicate-thumb', 'stale-ax', 'unstable'):
                    self.assertNotIn('gesture', [c for c, _ in self.calls])
                if fault == 'date-collision':
                    self.assertFalse(any(c == 'press' and i['target']['kind'] == 'ref' for c,i in self.calls))
                if fault == 'stop':
                    self.assertEqual('gesture', self.calls[-1][0])
                self.restore.assert_called_once()
                self.release.assert_called_once()

    def test_stop_interrupts_running_provider_read_then_restores(self):
        import threading
        ready = self.root / 'provider-child-ready'
        requested = []
        previous = setup._SETUP_STOP.get()
        def request_stop():
            deadline = time.monotonic() + 5
            while not ready.exists() and time.monotonic() < deadline:
                time.sleep(.01)
            if ready.exists():
                requested.append(time.monotonic())
            self.stopped = True
        thread = threading.Thread(target=request_stop)
        thread.start()
        def child_read(*args, **kwargs):
            return setup._run([sys.executable, '-c',
                'import pathlib,sys,time;pathlib.Path(sys.argv[1]).write_text("ready");time.sleep(30)', str(ready)],
                timeout=10, binary=True)
        def restored(*args):
            self.assertIs(previous, setup._SETUP_STOP.get())
        self.restore.side_effect = restored
        try:
            with patch.object(setup, 'adb', side_effect=child_read):
                code, _, extra = self.run_case()
            finished = time.monotonic()
        finally:
            thread.join(timeout=6)
        self.assertFalse(thread.is_alive())
        self.assertTrue(ready.exists(), 'Stop must follow the actual running I/O child')
        self.assertEqual(1, len(requested))
        self.assertLess(finished - requested[0], 2, 'Stop must interrupt before the 10s I/O timeout')
        self.assertEqual(130, code)
        self.assertTrue(extra['clamp_drag']['private_restored'])
        self.assertFalse(self.calls, 'No later UI operation may start after Stop')
        self.restore.assert_called_once()
        self.release.assert_called_once()

    def test_dependency_preflight_and_source_hash_refuse_before_actions(self):
        with patch.object(runner, 'require_clamp_pixels', side_effect=ValueError('missing Pillow')):
            code, _, extra = self.run_case()
        self.assertEqual(2, code)
        self.setup.assert_not_called()
        self.prepare.assert_not_called()
        self.assertFalse(self.calls)
        with patch.object(runner, '_CLAMP_SOURCE_SHA256', 'changed'):
            code, _, _ = self.run_case()
        self.assertEqual(2, code)
        self.assertFalse(self.calls)



    def use_filmstrip(self):
        marker='editorfilmstrips-'+'b'*32
        for key,name in list(self.state['fixtures'].items()):
            source=Path(name);destination=source.with_name('ewm-suite-'+marker+'-'+key+'.png')
            source.rename(destination);self.state['fixtures'][key]=str(destination)
        self.state['marker']=marker
        self.source=runner.REPO_ROOT/'docs/testing/agent-device/scripts/editor-filmstrip-switch@android.json'
        self.spec['edge_id']='editor-filmstrip-switch';self.spec['cmd'][self.spec['cmd'].index('--steps-file')+1]=str(self.source)
        def provider(serial,args,**kwargs):
            key=next(k for k,v in self.ids.items() if args[-1].endswith('/'+v))
            if self.fault=='filmstrip-provider-mismatch' and key=='B':key='A'
            return Path(self.state['fixtures'][key]).read_bytes()
        self.stack.enter_context(patch.object(setup,'adb',side_effect=provider))

    def test_filmstrip_real_A_B_A_fixed_32_source_mapping_and_no_clamp_tail(self):
        import hashlib
        self.use_filmstrip();code,_,extra=self.run_case();self.assertEqual(0,code,extra)
        proof=extra['filmstrip_switch'];self.assertNotIn('clamp_drag',extra)
        self.assertEqual('evidence_complete',proof['status']);self.assertTrue(proof['private_restored'])
        self.assertEqual(['A','B','A'],[b['focused'] for b in proof['editor_bindings'] if b['source_step'] in (23,27,31)])
        self.assertNotIn('nonce',proof);self.assertNotIn('gesture',proof);self.assertEqual([],proof['omitted_source_steps'])
        self.assertEqual(8,len(proof['provider_readbacks']));self.assertEqual(8,len(proof['date_queries']))
        mapping=[m for phase in proof['phases'] for m in phase['mapping'] if m['kind']=='action']
        self.assertEqual(list(range(1,33)),[m['source_step'] for m in mapping]);self.assertEqual(list(range(1,33)),[m['step'] for m in mapping])
        self.assertEqual(31,len([e for e in self.events if e.get('shot')]))
        for phase in proof['phases']:
            self.assertEqual(runner._FILMSTRIP_SOURCE_SHA256,phase['canonical_source_sha256'])
            self.assertEqual(phase['source_sha256'],hashlib.sha256(Path(phase['source']).read_bytes()).hexdigest())
            self.assertEqual(phase['script_sha256'],hashlib.sha256(Path(phase['script']).read_bytes()).hexdigest())
        self.assertFalse(any(c in ('gesture','fill') for c,i in self.calls))
        self.assertEqual(1,sum(c=='open' for c,i in self.calls));self.assertEqual('label="Choose images"',next(i['selector'] for c, i in self.calls if c == 'wait' and 'selector' in i));self.assertEqual(1,sum(c=='press' and i.get('target',{}).get('selector')=='label="Choose images"' for c,i in self.calls))
        self.setup.assert_called_once();self.restore.assert_called_once();self.release.assert_called_once()

    def test_filmstrip_owned_cards_split_across_adjacent_picker_seconds(self):
        self.use_filmstrip()
        self.fault = 'split-time-group'
        code, _, extra = self.run_case()
        self.assertEqual(0, code, extra)
        proof = extra['filmstrip_switch']
        self.assertEqual('evidence_complete', proof['status'])
        self.assertEqual([1791589607, 1791589608], proof['time_seconds'])
        self.assertEqual(set(self.ids.values()), set(proof['fixture_ids'].values()))
        self.assertEqual(8, len(proof['date_queries']))
        self.assertTrue(proof['private_restored'])

    def test_filmstrip_single_photo_stuck_B_fresh_AX_dates_and_stop_fail_closed(self):
        self.use_filmstrip()
        for fault in ('filmstrip-single-photo','filmstrip-B-stuck','filmstrip-AX-drift','date-collision','filmstrip-provider-mismatch','filmstrip-stop'):
            with self.subTest(fault=fault):
                self.fault=fault;self.stopped=self.in_picker=False;self.selected=set();self.focus='A';self.calls.clear()
                self.spec['step_evidence_root']=str(self.root/fault)
                self.restore.reset_mock();self.release.reset_mock()
                code,_,extra=self.run_case();self.assertEqual(130 if fault=='filmstrip-stop' else 2,code,extra)
                self.assertEqual('unverified',extra['filmstrip_switch']['status']);self.assertTrue(extra['filmstrip_switch']['private_restored'])
                self.assertNotIn('clamp_drag',extra)
                if fault=='filmstrip-stop':self.assertEqual('press',self.calls[-1][0])
                self.restore.assert_called_once();self.release.assert_called_once()
    def test_filmstrip_cli_console_persist_gate_and_manifest_for_complete_and_stop(self):
        self.use_filmstrip()
        for mode,stopped in (('cli',False),('console',True)):
            self.fault='filmstrip-stop' if stopped else None;self.stopped=self.in_picker=False;self.selected=set();self.focus='A';self.calls.clear()
            self.restore.reset_mock();self.release.reset_mock()
            built=runner._agent_device_spec('editor-filmstrip-switch','android','owned');built['agent_device_output']=str(self.root/(mode+'-output'))
            task=runner._record_task('edge:editor-filmstrip-switch@android#agent',built)
            rec={'id':'filmstrip-'+mode,'state':'running','started':'2026-10-10T00:00:00Z','tasks':[task]}
            holder=runner.ActiveRun(rec) if mode=='cli' else runner.RunManager()
            if mode=='console':holder.active=rec
            def sdk(*args,**kwargs):
                self.assertIn('filmstrip_switch_manifest',task)
                result=self.batch(*args,**kwargs)
                if self.stopped:holder.stop_requested=True
                return result
            with patch.object(runner,'RUNS_DIR',self.root/'records'),patch.object(runner,'ensure_device_ready',return_value={'id':'owned','platform':'android'}),patch.object(runner,'ensure_pinned_agent_device'),patch.object(runner,'_ingest_agent_device_result',return_value={'agent_device_state':'review_required','cases':[{}],'layers':{}}),patch.object(runner,'_run_batched_steps',side_effect=sdk):
                if mode=='cli':runner._execute_task(holder,rec,task,io.StringIO())
                else:holder._execute_one_task(rec,task,io.StringIO())
                runner.finalize_record(rec);saved=json.loads((runner.RUNS_DIR/(rec['id']+'.json')).read_text())['tasks'][0]
            proof=saved['filmstrip_switch'];self.assertTrue(proof['private_restored']);self.assertEqual(proof['manifest'],saved['filmstrip_switch_manifest'])
            self.assertEqual('stopped' if stopped else 'review_required',saved['state']);self.assertNotIn('clamp_drag',saved)
            self.restore.assert_called_once();self.release.assert_called_once()
    def test_filmstrip_exit_zero_without_restored_switch_evidence_is_uncovered(self):
        spec=dict(self.spec,edge_id='editor-filmstrip-switch')
        for gate in (None,{'status':'evidence_complete','private_restored':False}):
            if gate:spec['filmstrip_switch']=gate
            with patch.object(runner,'_ingest_agent_device_result',return_value={'agent_device_state':'review_required','cases':[{}],'layers':{}}):extra=runner.ingest_agent_device_result(spec,0)
            self.assertEqual('uncovered',extra['agent_device_state']);self.assertFalse(extra['layers']['green_from_process_zero'])



class AndroidExportFileChecks(unittest.TestCase):
    """Owned fixture/real PNG structure with fake SDK/provider only; no device operations."""
    def setUp(self):
        import hashlib
        from PIL import Image, ImageDraw
        self.temp = tempfile.TemporaryDirectory(); self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        self.real_apply_agent_setup = runner._apply_agent_setup
        self.stack = contextlib.ExitStack(); self.addCleanup(self.stack.close)
        self.stack.enter_context(patch.object(setup,'SETUP_BACKUPS',self.root/'locks'))
        marker = 'exportsavesucces-'+'c'*32
        fixtures = setup.make_fixtures(self.root,marker)
        self.nonce = 'E2E-'+marker[-12:]
        self.sentinel = 'EWM-EXIF-'+marker
        exif = Image.Exif(); exif[270]=self.sentinel
        with Image.open(fixtures['A']) as im: im.save(fixtures['A'],exif=exif)
        self.input = fixtures['A'].read_bytes()
        with Image.open(fixtures['A']) as im:
            out = im.convert('RGB'); draw = ImageDraw.Draw(out)
            for x in range(80,850,40): draw.rectangle((x,180,x+7,202),fill=(212,153,25))
            buf=io.BytesIO();out.save(buf,format='PNG');self.output=buf.getvalue()
        self.state={'setup':'editor','platform':'android','serial':'owned','marker':marker,
            'source_id':'321','fixtures':{k:str(v) for k,v in fixtures.items()},'private_backup':{p:None for p in setup.ANDROID_CONFIG+setup.EXPORT_CONTROL_PATHS},
            'display_backup':{},'mutated':True,'export_source':{'sentinel':self.sentinel,'sha256':hashlib.sha256(self.input).hexdigest()},
            'export_control':{'mode':'observe-next','run_id':'run'}}
        setup._claim_setup(self.state,self.root);self.state['phase']='active';self.state['mutated']=True;setup._save_setup(self.state)
        self.source=runner.REPO_ROOT/'docs/testing/agent-device/scripts/export-save-success@android.json'
        self.spec={'builder':'agent-device','edge_id':'export-save-success','agent_platform':'android','serial':'owned',
            'step_evidence_root':str(self.root/'run'),'agent_device_output':str(self.root/'output'),
            'cmd':['fake','batch','--steps-file',str(self.source),'--platform','android','--serial','owned','--session','owned']}
        self.fields={'_id':'777','_display_name':'ewm_123.png','relative_path':'Pictures/EasyWaterMark/','owner_package_name':setup.ANDROID_PACKAGE,
            'mime_type':'image/png','is_pending':'0','_size':str(len(self.output)),'width':'960','height':'640'}
        self.text,self.exported,self.deleted,self.stopped='original',False,False,False
        self.fault=None;self.calls=[];self.reads=0
        for target,name,kwargs in (
            (runner,'maybe_prepare_ios_runner',{}),(runner,'_apply_agent_setup',{'return_value':self.state}),
            (runner,'_restore_agent_setup',{'side_effect':lambda state,log:setup._restore_export_output(state)}),(runner,'release_agent_session',{}),(runner,'_publish_agent_device_live',{}),
            (setup,'adb_shell',{'side_effect':self.shell}),(setup,'export_provider_read',{'side_effect':self.read}),
            (setup,'_arm_export_control',{}),(setup,'_capture_export_control',{'side_effect':self.capture}),
            (runner,'_run_batched_steps',{'side_effect':self.batch}),
            (runner,'_ingest_agent_device_result',{'return_value':{'agent_device_state':'review_required','cases':[{}],'layers':{}}})):
            mock=self.stack.enter_context(patch.object(target,name,**kwargs))
            if name=='_restore_agent_setup':self.restore=mock
            if name=='release_agent_session':self.release=mock
    def shell(self,serial,*args,**kwargs):
        self.assertEqual('owned',serial)
        if args[:2]==('content','delete'):
            self.assertTrue(self.exported and not self.deleted)
            self.assertEqual(setup.MEDIA+'/777',args[-1]);self.deleted=True;return 'Deleted 1 rows.'
        self.assertEqual(('content','query'),args[:2])
        uri=args[args.index('--uri')+1];projection=args[args.index('--projection')+1]
        if uri.endswith('/777'):
            rows=[] if self.deleted else [self.fields if projection!='_id' else {'_id':'777'}]
        elif args[-1].startswith('_id=321'):rows=[{'_id':'321'}]
        else:
            ids=['9']+(['777'] if self.exported and not self.deleted else [])
            if self.fault=='collision' and self.exported and not self.deleted:ids+=['888']
            rows=[{'_id':i} for i in ids]
        return '\n'.join('Row: '+str(i)+' '+', '.join(k+'='+v for k,v in row.items()) for i,row in enumerate(rows)) if rows else 'No result found.'
    def read(self,serial,uri,*args,**kwargs):
        if uri.endswith('/321'):return self.input
        self.assertTrue(uri.endswith('/777'))
        self.reads+=1
        if self.fault=='changed-output' and self.reads==2:return self.output+b'changed'
        if self.fault=='stop' and self.reads==2:self.stopped=True
        return self.output
    def capture(self,state):
        run_id=Path(self.spec['step_evidence_root']).name
        control={'mode':'observe-next','run_id':run_id,'fixture_uri':setup.MEDIA+'/321','marker_absent':True,'clock':{'device_ms':1},
            'clock_end':{'device_ms':9},'expires_at_ms':10,'events':[{'run_id':run_id,'event':e,'timestamp_ms':n} for n,e in enumerate(('ready','entered','outcome_success','cleared'),2)]}
        control['events'][2]['output_uri']=setup.MEDIA+('/888' if self.fault=='wrong-uri' else '/777')
        if self.fault=='missing-observer':control['events']=[]
        (self.root/'export-control-events.json').write_text(json.dumps(control))
    def snapshot(self):
        return {'appBundleId':setup.ANDROID_PACKAGE,'truncated':False,'visibility':{'partial':False},'snapshotQuality':{'state':'healthy'},'nodes':[
            {'index':1,'identifier':'watermarkTextContent','parentIndex':None,'hittable':True},
            {'index':2,'parentIndex':1,'type':'android.widget.Button','label':'Watermark text, '+self.text}]}
    def batch(self,cmd,rows,log,tee,on_proc,on_event,should_stop,platform,env,**kwargs):
        for row in rows:
            command,inp=row['command'],row['input'];self.calls.append(command)
            if command=='fill':self.text=inp['text']
            if command=='press' and inp['target'].get('selector')=='id="sharedComposeExportPrimary"':self.exported=True
            if command=='screenshot':setup.write_png(Path(inp['path']),2,2,lambda y:b'\x11\x22\x33'*2)
            data=self.snapshot() if command=='snapshot' else {}
            log.write(json.dumps({'success':True,'data':{'total':1,'executed':1,'results':[{'step':1,'command':command,'ok':True,'data':data}]}})+'\n')
            on_event(platform,{'type':'replay_action_stop','step':row['n'],'command':command,'ok':True})
        return 0
    def run_case(self):
        self.state['export_control']['run_id']=Path(self.spec['step_evidence_root']).name;setup._save_setup(self.state)
        return runner.run_task(self.spec,io.StringIO(),should_stop=lambda:self.stopped)
    def test_real_structure_uri_two_readbacks_cleanup_and_manifest(self):
        code,_,extra=self.run_case();self.assertEqual(0,code,extra)
        proof=extra['export_file'];self.assertEqual('evidence_complete',proof['status']);self.assertTrue(proof['private_restored'])
        self.assertTrue(proof['baseline_preserved']);self.assertEqual('verified_deleted',proof['cleanup']);self.assertEqual(3,self.reads)
        self.assertEqual('pending',proof['independent_image_QA']);self.assertFalse(proof['human_confirmation'])
        self.assertEqual('pending_independent_image_QA',proof['structure']['exact_nonce_pixel_review'])
        indices=[m['source_step'] for phase in proof['phases'] for m in phase['mapping'] if m['kind']=='action']
        self.assertEqual(list(range(1,18)),indices);self.restore.assert_called_once();self.release.assert_called_once()
    def test_collision_missing_observer_wrong_uri_changed_bytes_stop_are_not_claimed(self):
        for fault in ('collision','missing-observer','wrong-uri','changed-output'):
            with self.subTest(fault=fault):
                # Each immutable transaction receives a separate run folder; never rewrite previous evidence.
                self.spec['step_evidence_root']=str(self.root/('run-'+fault));self.state.pop('export_output',None)
                self.fault=fault;self.exported=self.deleted=self.stopped=False;self.reads=0
                code,_,extra=self.run_case();self.assertNotEqual(0,code);self.assertEqual('unverified',extra['export_file']['status'])
                self.assertFalse(self.deleted);self.assertNotIn('export_output',self.state);self.assertTrue(extra['export_file']['private_restored'])
        self.assertEqual(4,self.restore.call_count);self.assertEqual(4,self.release.call_count)
    def test_stop_after_proven_readbacks_cleans_owned_output_and_restores(self):
        self.fault='stop'
        code,_,extra=self.run_case()
        self.assertEqual(130,code);self.assertTrue(self.deleted)
        self.assertEqual('unverified',extra['export_file']['status']);self.assertEqual('verified_deleted',extra['export_file']['cleanup'])
        self.assertTrue(extra['export_file']['private_restored']);self.restore.assert_called_once();self.release.assert_called_once()
    def test_owned_metadata_rejection_still_cleans_exact_output(self):
        self.output=self.input;self.fields['_size']=str(len(self.output))
        code,_,extra=self.run_case()
        self.assertNotEqual(0,code);self.assertTrue(self.deleted)
        self.assertEqual('verified_deleted',extra['export_file']['cleanup']);self.assertTrue(extra['export_file']['private_restored'])
    def test_owned_wrong_geometry_is_cleaned_but_rejected(self):
        self.fields['width']='961'
        code,_,extra=self.run_case()
        self.assertNotEqual(0,code);self.assertTrue(self.deleted)
        self.assertEqual('verified_deleted',extra['export_file']['cleanup'])
    def test_foreign_run_observer_refuses_before_any_sdk_action(self):
        self.state['export_control']['run_id']='foreign';setup._save_setup(self.state)
        code,_,extra=runner.run_task(self.spec,io.StringIO())
        self.assertNotEqual(0,code);self.assertEqual([],self.calls);self.assertFalse(self.exported)
        self.restore.assert_called_once()
        control={'mode':{},'run_id':'foreign','fixture_uri':setup.MEDIA+'/42','expires_at_ms':0}
        with self.assertRaises(ValueError):setup._protect_previous_export_control('owned',json.dumps(control).encode())
    def test_metadata_residue_and_plain_source_cannot_pass_structure(self):
        path=self.root/'output-png.png';path.write_bytes(self.input)
        with self.assertRaisesRegex(ValueError,'metadata'):runner._export_png_structure(Path(self.state['fixtures']['A']),path,self.sentinel)
        from PIL import Image
        with Image.open(io.BytesIO(self.input)) as im:im.convert('RGB').save(path)
        with self.assertRaisesRegex(ValueError,'glyph'):runner._export_png_structure(Path(self.state['fixtures']['A']),path,self.sentinel)
    def test_process_zero_cannot_replace_file_gate(self):
        for gate in (None,{'status':'evidence_complete','private_restored':False},{'status':'evidence_complete','private_restored':True,'cleanup':'verified_deleted'}):
            spec=dict(self.spec)
            if gate:spec['export_file']=gate
            extra=runner.ingest_agent_device_result(spec,0)
            self.assertEqual('uncovered',extra['agent_device_state']);self.assertFalse(extra['layers']['green_from_process_zero'])
    def test_current_case_only_setup_and_returned_uri_type_fail_closed(self):
        with patch.object(runner,'apply_setup',return_value={'journal':'owned'}) as apply:
            spec=dict(self.spec,setup='editor',device={'id':'owned'})
            self.real_apply_agent_setup(spec,io.StringIO())
            self.assertEqual('run',apply.call_args.kwargs['export_success_run_id'])
            spec['edge_id']='export-system-share';self.real_apply_agent_setup(spec,io.StringIO())
            self.assertNotIn('export_success_run_id',apply.call_args.kwargs)
        self.capture(self.state);control=json.loads((self.root/'export-control-events.json').read_text())
        for uri in (None,42,'',setup.MEDIA+'/321','file:///tmp/not-owned'):
            control['events'][2]['output_uri']=uri
            with self.assertRaises(ValueError):runner._export_returned_uri(control,'run',setup.MEDIA+'/321')
    def test_cli_and_console_preserve_failed_file_gate_manifest(self):
        for mode in ('cli','console'):
            task={'id':'edge:export-save-success@android#agent','edge':'export-save-success','platform':'android','state':'pending'}
            rec={'id':mode,'state':'running','tasks':[task]}
            holder=runner.ActiveRun(rec) if mode=='cli' else runner.RunManager()
            if mode=='console':holder.active=rec
            spec=dict(self.spec);self.fault='missing-observer';self.exported=self.deleted=self.stopped=False;self.reads=0
            self.state['export_control']['run_id']=mode;setup._save_setup(self.state)
            with patch.object(runner,'RUNS_DIR',self.root/'records'),patch.object(runner,'task_run_spec',return_value=spec):
                if mode=='cli':runner._execute_task(holder,rec,task,io.StringIO())
                else:holder._execute_one_task(rec,task,io.StringIO())
                self.assertEqual('failed',task['state']);self.assertTrue(task['export_file']['private_restored'])
                self.assertEqual(task['export_file']['manifest'],task['export_file_manifest'])
    def test_claimed_cleanup_failure_preserves_restore_and_gate_failure(self):
        with patch.object(setup,'_restore_export_output',side_effect=ValueError('actual cleanup failed')):
            with self.assertRaises(ValueError):self.run_case()
        proof=json.loads(next((self.root/'run').glob('scripts/*/export-file.json')).read_text())
        self.assertFalse(self.deleted);self.assertEqual('claimed',proof['cleanup'])
        self.assertFalse(proof['private_restored']);self.restore.assert_called_once();self.release.assert_called_once()


class AndroidUiRefreshHarnessChecks(unittest.TestCase):
    """Android harness readers of the refreshed editor (UI refresh 4-Z onward)."""

    def gate(self, dump):
        clock, reads = [0.0], []
        def tick():
            clock[0] += 1
            return clock[0]
        def read(serial):
            reads.append(dump)
            return dump
        with patch.object(setup, 'android_frame_hash', return_value=b'same'), \
                patch.object(setup, 'android_ui_xml', side_effect=read), \
                patch.object(setup.time, 'time', side_effect=tick), patch.object(setup.time, 'sleep'):
            try:
                setup.android_wait_editor_ready('fake-serial')
            finally:
                self.assertTrue(reads, 'the gate must read a real dump')

    def test_editor_gate_needs_the_primary_test_id_and_no_launch_or_about_marker(self):
        editor = '<node resource-id="sharedComposeSaveButton" text="" content-desc=""/><node text="Export"/>'
        self.gate(editor)
        # A label alone is not the editor; About or Launch markers beside the id are not either.
        for wrong in ('<node text="Export"/>', '<node text="Save"/>',
                      editor + '<node text="Version"/>', editor + '<node text="Choose images"/>'):
            with self.subTest(dump=wrong):
                with self.assertRaisesRegex(ValueError, 'need id sharedComposeSaveButton'):
                    self.gate(wrong)

    def test_content_entry_is_pressable_only_through_its_one_known_control(self):
        def snap(*nodes):
            return {'nodes': list(nodes)}
        wrapper = {'index': 1, 'parentIndex': None, 'identifier': 'watermarkTextContent'}
        inner = {'index': 2, 'parentIndex': 1, 'identifier': 'editorPanel-content-text', 'hittable': True}
        self.assertTrue(runner._content_entry_hittable(snap(wrapper, inner), wrapper))
        self.assertFalse(runner._content_entry_hittable(snap(wrapper, dict(inner, hittable=None)), wrapper))
        self.assertFalse(runner._content_entry_hittable(snap(wrapper, inner, dict(inner, index=3)), wrapper))
        self.assertFalse(runner._content_entry_hittable(snap(wrapper, dict(inner, identifier='other')), wrapper))
        icon = {'index': 4, 'parentIndex': None, 'identifier': 'watermarkTextTemplateIcon'}
        button = {'index': 5, 'parentIndex': 4, 'identifier': 'editorPanel-content-templateList', 'hittable': True}
        self.assertTrue(runner._content_entry_hittable(snap(icon, button), icon))
        self.assertTrue(runner._content_entry_hittable(snap(dict(wrapper, hittable=True)), dict(wrapper, hittable=True)))

    def test_template_row_is_pressable_through_one_untagged_apply_area(self):
        row = {'index': 1, 'parentIndex': None, 'identifier': 'templateRow-1'}
        area = {'index': 2, 'parentIndex': 1, 'identifier': None, 'hittable': True}
        delete = {'index': 3, 'parentIndex': 1, 'identifier': 'templateDeleteButton-1', 'hittable': True}
        self.assertTrue(runner._template_row_hittable({'nodes': [row, area, delete]}, row))
        self.assertFalse(runner._template_row_hittable({'nodes': [row, delete]}, row))
        self.assertFalse(runner._template_row_hittable({'nodes': [row, area, dict(area, index=4)]}, row))


class IosPhotosPreconditionChecks(unittest.TestCase):
    """iOS setup reads the simulator's Photos decision and never writes it."""
    UDID = 'AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE'

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.devices = Path(self.temp.name) / 'simulators'
        (self.devices / self.UDID / 'data').mkdir(parents=True)
        self.stack = contextlib.ExitStack()
        self.stack.enter_context(patch.object(setup, 'IOS_SIMULATOR_DEVICES', self.devices))
        self.addCleanup(self.temp.cleanup)
        self.addCleanup(self.stack.close)

    def test_decided_states_pass_and_are_read_only(self):
        for decisions in ({'kTCCServicePhotos': 0, 'kTCCServicePhotosAdd': 2},
                          {'kTCCServicePhotos': 3}, {'kTCCServicePhotos': 2}):
            with self.subTest(decisions=decisions):
                db = write_fake_ios_tcc(self.devices, self.UDID, decisions)
                before = db.read_bytes()
                setup.ios_require_photos_decided(self.UDID)
                self.assertEqual(before, db.read_bytes())

    def test_undecided_states_fail_with_the_preparation_commands(self):
        with self.assertRaisesRegex(ValueError, 'Photos precondition is unmet.*simctl privacy'):
            setup.ios_require_photos_decided(self.UDID)  # no TCC.db yet: never asked
        for decisions in ({'kTCCServicePhotosAdd': 2}, {'kTCCServicePhotos': 0},
                          {'kTCCServicePhotos': 0, 'kTCCServicePhotosAdd': 0}):
            with self.subTest(decisions=decisions):
                write_fake_ios_tcc(self.devices, self.UDID, decisions)
                with self.assertRaisesRegex(ValueError, 'Photos precondition is unmet'):
                    setup.ios_require_photos_decided(self.UDID)

    def test_unknown_simulator_and_other_clients_do_not_count(self):
        with self.assertRaisesRegex(ValueError, 'no CoreSimulator data directory'):
            setup.ios_require_photos_decided('BBBBBBBB-BBBB-CCCC-DDDD-EEEEEEEEEEEE')
        db = write_fake_ios_tcc(self.devices, self.UDID, {'kTCCServicePhotos': 2})
        import sqlite3
        connection = sqlite3.connect(db)
        connection.execute("UPDATE access SET client = 'com.example.other'")
        connection.commit()
        connection.close()
        self.assertEqual({'kTCCServicePhotos': None, 'kTCCServicePhotosAdd': None},
                         setup.ios_photos_authorization(self.UDID))

    def test_ios_setup_stops_before_touching_the_app_when_undecided(self):
        with patch.object(setup, 'simctl') as simctl, patch.object(setup, 'SETUP_BACKUPS', Path(self.temp.name) / 'locks'):
            with self.assertRaisesRegex(ValueError, 'Photos precondition is unmet'):
                setup.apply_setup('editor', platform='ios', folder=Path(self.temp.name) / 'evidence',
                                  marker='edge', udid=self.UDID)
            simctl.assert_not_called()
        self.assertEqual([], list((Path(self.temp.name) / 'locks').glob('*.lock')))

if __name__ == '__main__':
    unittest.main()
