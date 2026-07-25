#!/usr/bin/env python3
"""
Simple TUI to manage the UI and Manager services for local development.

Features:
- Start / Stop UI service (runs `java -jar ui-service/target/ui-service-1.0.0-SNAPSHOT.jar`)
- Start / Stop Manager service (builds with maven then runs jar)
- Health checks for UI and Manager
- View last lines of logs

Usage: python3 scripts/tui.py
"""
import curses
import os
import shlex
import signal
import subprocess
import sys
import time
import webbrowser
import re

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
UI_JAR = os.path.join(ROOT, 'ui-service', 'target', 'ui-service-1.0.0-SNAPSHOT.jar')
MGR_JAR = os.path.join(ROOT, 'manager-service', 'target', 'manager-service-1.0.0-SNAPSHOT.jar')
UI_LOG = '/tmp/ui-service.log'
MGR_LOG = '/tmp/manager-service.log'
UI_PIDFILE = '/tmp/ui-service.pid'
MGR_PIDFILE = '/tmp/manager-service.pid'
KC_PF_LOG = '/tmp/keycloak-pf.log'
KC_PF_PIDFILE = '/tmp/keycloak-pf.pid'
LOCAL_MANAGER_BASE_URL = os.environ.get('LOCAL_MANAGER_BASE_URL', 'http://localhost:8081')
LOCAL_KEYCLOAK_ISSUER_URI = os.environ.get('LOCAL_KEYCLOAK_ISSUER_URI', 'http://localhost:30180/realms/mapreduce')
LOCAL_KEYCLOAK_ADMIN_URL = os.environ.get('LOCAL_KEYCLOAK_ADMIN_URL', 'http://localhost:30180')
UI_URL = os.environ.get('UI_URL', 'http://localhost:8080')


def run(cmd, cwd=None, env=None, stdout=None, stderr=None):
    return subprocess.run(cmd, shell=True, cwd=cwd, env=env, stdout=stdout, stderr=stderr)


def start_process(cmd, pidfile, logfile, cwd=None, env=None):
    if os.path.exists(pidfile):
        try:
            pid = int(open(pidfile).read().strip())
            os.kill(pid, 0)
            return False, f"Already running (pid={pid})"
        except Exception:
            pass
    with open(logfile, 'a') as lf:
        # start detached process in its own process group
        p = subprocess.Popen(cmd, shell=True, cwd=cwd, env=env, stdout=lf, stderr=lf, preexec_fn=os.setsid)
        open(pidfile, 'w').write(str(p.pid))
    return True, f"Started (pid={p.pid})"


def stop_process(pidfile):
    if not os.path.exists(pidfile):
        return False, 'Not running'
    try:
        pid = int(open(pidfile).read().strip())
        ok, msg = terminate_process_group(pid, timeout=5)
        try:
            if os.path.exists(pidfile):
                os.remove(pidfile)
        except Exception:
            pass
        return ok, msg
    except Exception as e:
        return False, f'Failed to stop: {e}'


def is_running(pidfile):
    if not os.path.exists(pidfile):
        return False
    try:
        pid = int(open(pidfile).read().strip())
        os.kill(pid, 0)
        return True
    except Exception:
        try:
            os.remove(pidfile)
        except Exception:
            pass
        return False


def tail_file(path, lines=200):
    if not os.path.exists(path):
        return f"No log at {path}\n"
    cmd = f"tail -n {lines} {shlex.quote(path)}"
    p = subprocess.run(cmd, shell=True, capture_output=True, text=True)
    return p.stdout


def health_check(url):
    try:
        p = subprocess.run(['curl', '-sS', '-o', '/dev/null', '-w', '%{http_code}', url], capture_output=True, text=True)
        return p.stdout.strip()
    except Exception:
        return '000'


def ui_env():
    env = os.environ.copy()
    env['MANAGER_BASE_URL'] = LOCAL_MANAGER_BASE_URL
    env.setdefault('KEYCLOAK_ISSUER_URI', LOCAL_KEYCLOAK_ISSUER_URI)
    env.setdefault('KEYCLOAK_ADMIN_URL', LOCAL_KEYCLOAK_ADMIN_URL)
    if env.get('DISABLE_UI_SECURITY', '').lower() == 'true':
        env['DISABLE_UI_SECURITY'] = 'true'
    return env


def open_ui_browser():
    try:
        if webbrowser.open_new_tab(UI_URL):
            return True, f'Opened {UI_URL} in the browser'
    except Exception:
        pass
    try:
        subprocess.Popen(['xdg-open', UI_URL], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return True, f'Opened {UI_URL} via xdg-open'
    except Exception as e:
        return False, f'Could not open browser automatically: {e}'


def _find_ui_pids():
    """Return a list of PIDs for running ui-service jar processes."""
    try:
        out = subprocess.check_output(['ps', '-eo', 'pid,args'], text=True)
    except Exception:
        return []
    pids = []
    for line in out.splitlines():
        # match either full path jar or jar filename
        if 'ui-service-1.0.0-SNAPSHOT.jar' in line or UI_JAR in line:
            try:
                pid = int(line.split(None, 1)[0])
                pids.append(pid)
            except Exception:
                pass
    return pids


def _pid_listening_on_port(port):
    """Return a pid integer if some process is listening on TCP port, else None."""
    try:
        out = subprocess.check_output(['ss', '-ltnp'], text=True, stderr=subprocess.DEVNULL)
    except Exception:
        return None
    for line in out.splitlines():
        if f':{port} ' in line or f':{port}\n' in line or f':{port}:' in line:
            m = re.search(r'pid=(\d+)', line)
            if m:
                try:
                    return int(m.group(1))
                except Exception:
                    pass
    return None


def ensure_single_ui_instance(port=8080):
    """Ensure there's a single ui-service process. If one already listens on port, reuse it.
    Returns (reused: bool, message: str).
    If reused is False and message contains 'no-existing' caller should start a new process.
    """
    pids = _find_ui_pids()
    if not pids:
        return False, 'no-existing'

    listening = _pid_listening_on_port(port)
    # If there's a listener and it's one of the UI pids, reuse it and kill others
    if listening and listening in pids:
        other = [p for p in pids if p != listening]
        killed = 0
        for pid in other:
            ok, _ = terminate_process_group(pid, timeout=5)
            if ok:
                killed += 1
        # write pidfile for the listening one
        try:
            open(UI_PIDFILE, 'w').write(str(listening))
        except Exception:
            pass
        return True, f'Reused UI process pid={listening} listening on {port}. Killed {killed} duplicate(s)'

    # No single listener found — pick newest pid to keep, kill the rest
    keep = max(pids)
    others = [p for p in pids if p != keep]
    killed = 0
    for pid in others:
        ok, _ = terminate_process_group(pid, timeout=5)
        if ok:
            killed += 1
    try:
        open(UI_PIDFILE, 'w').write(str(keep))
    except Exception:
        pass
    return True, f'Reused UI process pid={keep} (killed {killed} other(s)); note: it may not be listening on {port}'


def terminate_process_group(pid, timeout=5):
    """Try graceful shutdown of a process group: SIGINT, wait, SIGTERM, wait, SIGKILL.
    Returns (True, message) if process no longer exists, else (False, message).
    """
    try:
        pg = os.getpgid(pid)
    except Exception:
        return True, f'Process {pid} not found'

    # send SIGINT first
    try:
        os.killpg(pg, signal.SIGINT)
    except Exception:
        try:
            os.kill(pid, signal.SIGINT)
        except Exception:
            pass

    end = time.time() + max(0.5, timeout / 2)
    while time.time() < end:
        try:
            os.kill(pid, 0)
            time.sleep(0.2)
        except Exception:
            return True, f'Process {pid} terminated after SIGINT'

    # escalate to SIGTERM
    try:
        os.killpg(pg, signal.SIGTERM)
    except Exception:
        try:
            os.kill(pid, signal.SIGTERM)
        except Exception:
            pass

    end = time.time() + max(0.5, timeout / 2)
    while time.time() < end:
        try:
            os.kill(pid, 0)
            time.sleep(0.2)
        except Exception:
            return True, f'Process {pid} terminated after SIGTERM'

    # last resort SIGKILL
    try:
        os.killpg(pg, signal.SIGKILL)
    except Exception:
        try:
            os.kill(pid, signal.SIGKILL)
        except Exception:
            pass

    time.sleep(0.2)
    try:
        os.kill(pid, 0)
        return False, f'Process {pid} still alive after SIGKILL'
    except Exception:
        return True, f'Process {pid} killed with SIGKILL'


def ensure_keycloak_port_forward():
    code = health_check(f'{LOCAL_KEYCLOAK_ISSUER_URI}/.well-known/openid-configuration')
    if code == '200':
        return True, f'Keycloak already reachable at {LOCAL_KEYCLOAK_ISSUER_URI}'
    ok, msg = start_process(
        'kubectl port-forward -n mapreduce service/keycloak 30180:8080',
        KC_PF_PIDFILE,
        KC_PF_LOG,
        cwd=ROOT,
    )
    if ok:
        return True, 'Started Keycloak port-forward on localhost:30180'
    return False, msg


def ensure_manager_port_forward():
    code = health_check('http://localhost:8081/actuator/health')
    if code == '200':
        return True, 'Manager already healthy at localhost:8081'
    ok, msg = start_process(
        'kubectl port-forward -n mapreduce service/manager-service 8081:8081',
        MGR_PIDFILE,
        MGR_LOG,
        cwd=ROOT,
    )
    if ok:
        return True, 'Started manager port-forward on localhost:8081'
    return False, msg


def show_text(stdscr, title, text):
    stdscr.clear()
    h, w = stdscr.getmaxyx()
    try:
        stdscr.addnstr(1, 2, title, max(0, w - 4), curses.A_BOLD)
    except curses.error:
        pass

    max_lines = max(1, h - 4)
    y = 3
    for line in text.splitlines()[:max_lines]:
        try:
            stdscr.addnstr(y, 2, line, max(0, w - 4))
        except curses.error:
            pass
        y += 1
        if y >= h - 2:
            break

    try:
        stdscr.addnstr(h - 2, 2, 'Press any key to continue...', max(0, w - 4))
    except curses.error:
        pass
    stdscr.refresh()
    stdscr.getch()


MENU = [
    'Start UI service (auto Keycloak/Manager)',
    'Stop UI service',
    'Ensure Manager port-forward (minikube)',
    'Ensure Keycloak port-forward (minikube)',
    'UI health',
    'Manager health (port-forwarded)',
    'Show UI log (last 200 lines)',
    'Show Keycloak port-forward log',
    'Show Manager logs from cluster',
    'Restart UI with DISABLE_UI_SECURITY=true',
    'Exit'
]


def draw_menu(stdscr, selected_idx):
    stdscr.clear()
    h, w = stdscr.getmaxyx()
    title = 'MapReduce Dev TUI — manage UI and Manager services'
    stdscr.addstr(1, max(0, (w - len(title)) // 2), title, curses.A_BOLD)
    for i, m in enumerate(MENU):
        x = 4
        y = 3 + i
        if i == selected_idx:
            stdscr.attron(curses.color_pair(1))
            text = f"> {m}"
            if len(text) > w - x - 1:
                text = text[:w - x - 4] + '...'
            try:
                stdscr.addstr(y, x, text)
            except curses.error:
                pass
            stdscr.attroff(curses.color_pair(1))
        else:
            text = f"  {m}"
            if len(text) > w - x - 1:
                text = text[:w - x - 4] + '...'
            try:
                stdscr.addstr(y, x, text)
            except curses.error:
                pass
    # statuses (place relative to terminal height)
    ui_status = 'running' if is_running(UI_PIDFILE) else 'stopped'
    mgr_status = 'running' if is_running(MGR_PIDFILE) else 'stopped'
    kc_status = 'running' if is_running(KC_PF_PIDFILE) else 'stopped'
    status_y = min(15, max(6, h - 5))
    try:
        s1 = f'UI: {ui_status}   UI log: {UI_LOG}'
        if len(s1) > w - 8:
            s1 = s1[:w - 11] + '...'
        stdscr.addstr(status_y, 4, s1)
    except curses.error:
        pass
    try:
        s2 = f'Manager: {mgr_status}   Manager log: {MGR_LOG}'
        if len(s2) > w - 8:
            s2 = s2[:w - 11] + '...'
        stdscr.addstr(status_y + 1, 4, s2)
    except curses.error:
        pass
    try:
        s3 = f'Keycloak PF: {kc_status}   Keycloak log: {KC_PF_LOG}'
        if len(s3) > w - 8:
            s3 = s3[:w - 11] + '...'
        stdscr.addstr(status_y + 2, 4, s3)
    except curses.error:
        pass
    try:
        footer = 'Use ↑/↓ to move, Enter to select, q to quit'
        stdscr.addstr(h-2, 4, footer[:max(0, w-8)])
    except curses.error:
        pass
    stdscr.refresh()


def main(stdscr):
    curses.curs_set(0)
    curses.start_color()
    curses.init_pair(1, curses.COLOR_BLACK, curses.COLOR_CYAN)
    selected = 0
    while True:
        draw_menu(stdscr, selected)
        key = stdscr.getch()
        if key in [curses.KEY_UP, ord('k')]:
            selected = (selected - 1) % len(MENU)
        elif key in [curses.KEY_DOWN, ord('j')]:
            selected = (selected + 1) % len(MENU)
        elif key in [ord('\n'), ord('\r')]:
            if selected == 0:  # start UI
                if not os.path.exists(UI_JAR):
                    show_text(stdscr, 'Start UI service', f'UI jar not found: {UI_JAR}\nPlease build with: mvn -f ui-service/pom.xml -DskipTests package')
                else:
                    kc_ok, kc_msg = ensure_keycloak_port_forward()
                    mgr_ok, mgr_msg = ensure_manager_port_forward()
                    # attempt to detect and reuse any existing UI processes
                    reused, reuse_msg = ensure_single_ui_instance(port=8080)
                    lines = [kc_msg if kc_ok else f'Keycloak PF: {kc_msg}', mgr_msg if mgr_ok else f'Manager PF: {mgr_msg}']
                    if reused and reuse_msg != 'no-existing':
                        # reused an existing process (and possibly cleaned duplicates)
                        lines.insert(0, reuse_msg)
                        browser_ok, browser_msg = open_ui_browser()
                        lines.append(browser_msg if browser_ok else f'Browser: {browser_msg}')
                        show_text(stdscr, 'Start UI service', '\n'.join(lines))
                    else:
                        # no existing UI process found — start a fresh one
                        ok, msg = start_process(f"java -jar {shlex.quote(UI_JAR)}", UI_PIDFILE, UI_LOG, cwd=ROOT, env=ui_env())
                        lines.insert(0, msg)
                        browser_ok, browser_msg = open_ui_browser()
                        lines.append(browser_msg if browser_ok else f'Browser: {browser_msg}')
                        show_text(stdscr, 'Start UI service', '\n'.join(lines))
            elif selected == 1:  # stop UI
                ok, msg = stop_process(UI_PIDFILE)
                show_text(stdscr, 'Stop UI service', msg)
            elif selected == 2:  # ensure manager port-forward
                ok, msg = ensure_manager_port_forward()
                show_text(stdscr, 'Ensure Manager port-forward', msg)
            elif selected == 3:  # ensure keycloak port-forward
                ok, msg = ensure_keycloak_port_forward()
                show_text(stdscr, 'Ensure Keycloak port-forward', msg)
            elif selected == 4:  # UI health
                code = health_check('http://localhost:8080/actuator/health')
                show_text(stdscr, 'UI health', f'UI health HTTP code: {code}')
            elif selected == 5:  # Manager health (port-forwarded)
                code = health_check('http://localhost:8081/actuator/health')
                show_text(stdscr, 'Manager health', f'Manager health HTTP code: {code} (ensure port-forward is running)')
            elif selected == 6:  # show UI log
                txt = tail_file(UI_LOG)
                show_text(stdscr, 'UI log', txt)
            elif selected == 7:  # show keycloak port-forward log
                txt = tail_file(KC_PF_LOG)
                show_text(stdscr, 'Keycloak port-forward log', txt)
            elif selected == 8:  # show manager logs from cluster
                rc = run('kubectl logs -n mapreduce -l app=manager-service --tail=50', cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
                if rc.returncode == 0:
                    output = rc.stdout.decode() if hasattr(rc.stdout, 'decode') else str(rc.stdout)
                    show_text(stdscr, 'Manager logs from cluster', output)
                else:
                    show_text(stdscr, 'Manager logs from cluster', 'Could not fetch logs. Is manager pod running? Check: kubectl get pods -n mapreduce')
            elif selected == 9:  # restart UI with DISABLE_UI_SECURITY
                if not os.path.exists(UI_JAR):
                    show_text(stdscr, 'Restart UI with DISABLE_UI_SECURITY=true', f'UI jar not found: {UI_JAR}\nPlease build first')
                else:
                    stop_process(UI_PIDFILE)
                    env = ui_env()
                    env['DISABLE_UI_SECURITY'] = 'true'
                    ensure_keycloak_port_forward()
                    ensure_manager_port_forward()
                    ok, msg = start_process(f"java -jar {shlex.quote(UI_JAR)}", UI_PIDFILE, UI_LOG, cwd=ROOT, env=env)
                    show_text(stdscr, 'Restart UI with DISABLE_UI_SECURITY=true', msg)
            elif selected == 10:
                break
        elif key in [ord('q'), ord('Q')]:
            break


if __name__ == '__main__':
    try:
        curses.wrapper(main)
    except KeyboardInterrupt:
        print('Exiting')
