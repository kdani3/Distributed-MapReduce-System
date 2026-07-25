#!/usr/bin/env python3
"""
Standalone web-based dev dashboard for managing the MapReduce stack.
Runs on port 9090 independently from the main UI service.
"""
from flask import Flask, render_template, jsonify, request
from services import ServiceManager
import json
import os

app = Flask(__name__, template_folder='templates', static_folder='static')
manager = ServiceManager()

# Enable CORS for development
@app.after_request
def after_request(response):
    response.headers.add('Access-Control-Allow-Origin', '*')
    response.headers.add('Access-Control-Allow-Headers', 'Content-Type')
    response.headers.add('Access-Control-Allow-Methods', 'GET,PUT,POST,DELETE,OPTIONS')
    return response


@app.route('/')
def index():
    """Serve the web UI"""
    return render_template('index.html')


@app.route('/api/status')
def get_status():
    """Get status of all services"""
    return jsonify(manager.get_status())


@app.route('/api/build/tests', methods=['POST'])
def build_tests():
    """Build and run tests"""
    result = manager.build_tests()
    return jsonify(result)


@app.route('/api/build/package', methods=['POST'])
def build_package():
    """Build Maven packages"""
    result = manager.build_package()
    return jsonify(result)


@app.route('/api/build/infra', methods=['POST'])
def build_infra():
    """Build K8s infrastructure"""
    result = manager.build_infrastructure()
    return jsonify(result)


@app.route('/api/start/local', methods=['POST'])
def start_local():
    """Start services locally"""
    result = manager.start_services_local()
    return jsonify(result)


@app.route('/api/start/k8s', methods=['POST'])
def start_k8s():
    """Deploy to Kubernetes"""
    result = manager.start_services_k8s()
    return jsonify(result)


@app.route('/api/stop', methods=['POST'])
def stop_all():
    """Stop all services"""
    result = manager.stop_services()
    return jsonify(result)


@app.route('/api/health/<service>')
def get_health(service):
    """Get health of a service"""
    result = manager.get_health(service)
    return jsonify(result)


@app.route('/api/logs/<service>')
def get_logs(service):
    """Get service logs"""
    lines = request.args.get('lines', 200, type=int)
    result = manager.get_logs(service, lines)
    return jsonify(result)


@app.route('/api/ports')
def get_ports():
    """Get listening ports"""
    result = manager.get_ports()
    return jsonify(result)


if __name__ == '__main__':
    port = os.environ.get('DEV_DASHBOARD_PORT', 8888)
    print(f"\n🚀 Dev Dashboard starting on http://localhost:{port}")
    print(f"📊 Open http://localhost:{port} in your browser\n")
    app.run(host='0.0.0.0', port=port, debug=False)
