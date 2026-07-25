#!/usr/bin/env python3
"""
Service management for the dev dashboard - single-click startup.
Handles minikube, deployment, port-forwards, and service health checks.
"""
import os
import subprocess
import time
import signal
from pathlib import Path

ROOT = os.path.abspath(os.path.dirname(__file__))
PROJECT_ROOT = os.path.abspath(os.path.join(ROOT, '..'))

KC_PF_PIDFILE = '/tmp/keycloak-pf.pid'
KC_PF_LOG = '/tmp/keycloak-pf.log'
MGR_PF_PIDFILE = '/tmp/manager-pf.pid'
MGR_PF_LOG = '/tmp/manager-pf.log'

LOCAL_KEYCLOAK_ISSUER_URI = 'http://localhost:30180/realms/mapreduce'


def run_cmd(cmd, cwd=None, timeout=300):
    """Execute command, return success and output"""
    try:
        result = subprocess.run(cmd, shell=True, cwd=cwd or PROJECT_ROOT,
                              capture_output=True, text=True, timeout=timeout)
        return result.returncode == 0, result.stdout + result.stderr
    except subprocess.TimeoutExpired:
        return False, 'Command timed out'
    except Exception as e:
        return str(e)


def health_check(url, timeout=5):
    """Check HTTP endpoint, return status code"""
    try:
        result = subprocess.run(['curl', '-sS', '-o', '/dev/null', '-w', '%{http_code}', url],
                              capture_output=True, text=True, timeout=timeout)
        return result.stdout.strip()
    except:
        return '000'


def start_pf(cmd, pidfile, logfile):
    """Start port-forward process"""
    if os.path.exists(pidfile):
        try:
            pid = int(Path(pidfile).read_text().strip())
            os.kill(pid, 0)
            return True, f"Already running (pid={pid})"
        except:
            pass

    try:
        with open(logfile, 'a') as lf:
            p = subprocess.Popen(cmd, shell=True, cwd=PROJECT_ROOT,
                               stdout=lf, stderr=subprocess.STDOUT, preexec_fn=os.setsid)
            Path(pidfile).write_text(str(p.pid))
        return True, f"Started (pid={p.pid})"
    except Exception as e:
        return False, f"Failed: {e}"


def stop_pf(pidfile):
    """Stop port-forward process"""
    if not os.path.exists(pidfile):
        return True, 'Not running'
    try:
        pid = int(Path(pidfile).read_text().strip())
        os.killpg(os.getpgid(pid), signal.SIGKILL)
        Path(pidfile).unlink(missing_ok=True)
        return True, 'Stopped'
    except:
        return False, 'Failed to stop'


def wait_for_condition(check_fn, timeout=180, interval=2, label=""):
    """Wait for a condition to be true"""
    deadline = time.time() + timeout
    while time.time() < deadline:
        if check_fn():
            return True
        time.sleep(interval)
    return False


class ServiceManager:
    def get_status(self):
        return {
            'keycloak_health': health_check(f'{LOCAL_KEYCLOAK_ISSUER_URI}/.well-known/openid-configuration'),
            'manager_health': health_check('http://localhost:8081/actuator/health'),
            'ui_health': health_check('http://localhost:8080/actuator/health'),
        }

    def build_tests(self):
        ok, output = run_cmd('mvn test -DskipITs -q')
        return {'success': ok, 'output': output}

    def build_package(self):
        ok, output = run_cmd('mvn -q -DskipTests package')
        return {'success': ok, 'output': output}

    def build_infrastructure(self):
        ok, output = run_cmd('bash k8s/deploy.sh')
        return {'success': ok, 'output': output}

    def start_services_local(self):
        """Single-click startup - handles minikube, deployment, and port-forwards"""
        messages = []

        # Step 1: Check/start minikube
        messages.append("=" * 50)
        messages.append("STEP 1: Checking Minikube")
        messages.append("=" * 50)

        try:
            ok, output = run_cmd('minikube status', timeout=10)
            if not ok or 'Running' not in output:
                messages.append("Starting minikube (this takes ~30-60 seconds)...")
                ok, output = run_cmd('minikube start', timeout=120)
                if not ok:
                    return {'success': False, 'messages': messages + [
                        "",
                        "❌ Failed to start minikube",
                        "Output:", output[:500]
                    ]}
                messages.append("✓ Minikube started")
            else:
                messages.append("✓ Minikube already running")
        except Exception as e:
            return {'success': False, 'messages': messages + [
                "",
                "❌ Minikube error: " + str(e),
                "Install minikube: https://minikube.sigs.k8s.io/docs/start/"
            ]}

        # Step 2: Wait for minikube to be fully ready
        messages.append("Waiting for Kubernetes cluster to be ready...")
        if not wait_for_condition(
            lambda: subprocess.run(['kubectl', 'cluster-info'],
                                 capture_output=True).returncode == 0,
            timeout=60):
            return {'success': False, 'messages': messages + [
                "❌ Kubernetes cluster not responding after minikube start"
            ]}
        messages.append("✓ Kubernetes cluster ready")

        # Step 3: Deploy infrastructure
        messages.append("")
        messages.append("=" * 50)
        messages.append("STEP 2: Deploying Infrastructure")
        messages.append("=" * 50)
        messages.append("Building and deploying to Kubernetes...")
        messages.append("(Postgres, MinIO, Keycloak - first run may take 5-10 minutes)")

        ok, output = run_cmd('bash k8s/deploy.sh', timeout=900)  # 15 minutes
        if not ok:
            return {'success': False, 'messages': messages + [
                "",
                "❌ Deployment failed",
                "",
                "Last 500 chars of output:",
                output[-500:] if output else "(no output)"
            ]}

        messages.append("✓ Infrastructure deployed")

        # Step 4: Wait for pods to be ready
        messages.append("")
        messages.append("=" * 50)
        messages.append("STEP 3: Waiting for Services to Start")
        messages.append("=" * 50)
        messages.append("Waiting for Keycloak pod to be ready...")

        ok = wait_for_condition(
            lambda: subprocess.run(['kubectl', 'get', 'pod', '-n', 'mapreduce',
                                  '-l', 'app=keycloak', '-o', 'jsonpath={.items[0].status.phase}'],
                                 capture_output=True, text=True).stdout.strip() == 'Running',
            timeout=180, interval=3)
        if not ok:
            return {'success': False, 'messages': messages + [
                "❌ Keycloak pod did not start",
                "Check: kubectl get pods -n mapreduce"
            ]}
        messages.append("✓ Keycloak pod running")

        messages.append("Waiting for Manager pod to be ready...")
        ok = wait_for_condition(
            lambda: subprocess.run(['kubectl', 'get', 'pod', '-n', 'mapreduce',
                                  '-l', 'app=manager-service', '-o', 'jsonpath={.items[0].status.phase}'],
                                 capture_output=True, text=True).stdout.strip() == 'Running',
            timeout=180, interval=3)
        if not ok:
            return {'success': False, 'messages': messages + [
                "❌ Manager pod did not start",
                "Check: kubectl get pods -n mapreduce"
            ]}
        messages.append("✓ Manager pod running")

        # Step 5: Set up port-forwards
        messages.append("")
        messages.append("=" * 50)
        messages.append("STEP 4: Setting Up Port-Forwards")
        messages.append("=" * 50)

        # Stop any existing port-forwards
        stop_pf(KC_PF_PIDFILE)
        stop_pf(MGR_PF_PIDFILE)
        time.sleep(1)

        messages.append("Starting Keycloak port-forward (30180 -> 8080)...")
        ok, msg = start_pf('kubectl port-forward -n mapreduce service/keycloak 30180:8080',
                          KC_PF_PIDFILE, KC_PF_LOG)
        if not ok:
            return {'success': False, 'messages': messages + [f"❌ {msg}"]}
        messages.append(f"✓ {msg}")

        messages.append("Waiting for Keycloak to respond...")
        if not wait_for_condition(
            lambda: health_check(f'{LOCAL_KEYCLOAK_ISSUER_URI}/.well-known/openid-configuration') == '200',
            timeout=60, interval=2):
            return {'success': False, 'messages': messages + [
                "⚠ Keycloak port-forward active but not responding yet",
                "This may take a moment - check http://localhost:30180 in a browser"
            ]}
        messages.append("✓ Keycloak responding")

        messages.append("Starting Manager port-forward (8081 -> 8081)...")
        ok, msg = start_pf('kubectl port-forward -n mapreduce service/manager-service 8081:8081',
                          MGR_PF_PIDFILE, MGR_PF_LOG)
        if not ok:
            return {'success': False, 'messages': messages + [f"⚠ {msg}"]}
        messages.append(f"✓ {msg}")

        messages.append("Waiting for Manager to respond...")
        if not wait_for_condition(
            lambda: health_check('http://localhost:8081/actuator/health') == '200',
            timeout=60, interval=2):
            messages.append("⚠ Manager port-forward active but not responding yet")
        else:
            messages.append("✓ Manager responding")

        # Step 6: Success!
        messages.append("")
        messages.append("=" * 50)
        messages.append("✅ ALL SYSTEMS RUNNING")
        messages.append("=" * 50)
        messages.append("Keycloak:  http://localhost:30180")
        messages.append("Manager:   http://localhost:8081")
        messages.append("UI:        http://localhost:8080")
        messages.append("")
        messages.append("Open http://localhost:8080 in your browser →")

        return {'success': True, 'messages': messages}

    def start_services_k8s(self):
        ok, output = run_cmd('bash k8s/deploy.sh')
        return {'success': ok, 'output': output}

    def stop_services(self):
        messages = []
        ok1, msg1 = stop_pf(KC_PF_PIDFILE)
        ok2, msg2 = stop_pf(MGR_PF_PIDFILE)
        messages.append(f"Keycloak port-forward: {msg1}")
        messages.append(f"Manager port-forward: {msg2}")
        return {'success': True, 'messages': messages}

    def get_health(self, service):
        urls = {
            'ui': 'http://localhost:8080/actuator/health',
            'manager': 'http://localhost:8081/actuator/health',
            'keycloak': f'{LOCAL_KEYCLOAK_ISSUER_URI}/.well-known/openid-configuration',
        }
        code = health_check(urls.get(service, 'http://localhost:8080/actuator/health'))
        return {'service': service, 'health': code, 'healthy': code == '200'}

    def get_logs(self, service, lines=200):
        files = {
            'ui': '/tmp/ui-service.log',
            'manager': MGR_PF_LOG,
            'keycloak': KC_PF_LOG,
        }
        logfile = files.get(service, '/tmp/ui-service.log')
        if not os.path.exists(logfile):
            return {'service': service, 'logs': f"No log at {logfile}"}
        try:
            result = subprocess.run(['tail', '-n', str(lines), logfile],
                                  capture_output=True, text=True)
            return {'service': service, 'logs': result.stdout}
        except:
            return {'service': service, 'logs': "Error reading log"}

    def get_ports(self):
        result = subprocess.run(['ss', '-ltnp'], capture_output=True, text=True)
        lines = result.stdout.split('\n')[:30]
        return {'ports': '\n'.join(lines)}
