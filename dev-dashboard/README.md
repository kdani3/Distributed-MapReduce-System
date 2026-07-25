# Dev Dashboard

A **standalone, independent web-based dashboard** for managing and monitoring the MapReduce development stack.

## Features

- 🚀 **Service Control**: Start/stop services locally or deploy to Kubernetes
- 🔨 **Build Operations**: Run tests, build packages, build infrastructure
- 📊 **Real-time Status**: Monitor health of UI, Manager, and Keycloak services
- 📝 **Log Viewer**: View logs from all services
- 🔄 **Auto-refresh**: Status updates every 10 seconds
- 🌐 **Mode Toggle**: Switch between Local and Kubernetes deployments

## Getting Started

### Prerequisites
- Python 3.8+
- Flask installed
- `kubectl` in PATH (for Kubernetes operations)
- Project built: `mvn clean package -DskipTests`

### Installation

```bash
cd dev-dashboard
pip install -r requirements.txt
```

### Running

```bash
python app.py
```

The dashboard will be available at: **http://localhost:9090**

### Configuration

Set a custom port with environment variable:

```bash
DEV_DASHBOARD_PORT=8888 python app.py
```

## Architecture

### Independent from Main App
- Runs on port 9090 (separate from UI service on 8080)
- No authentication required
- Works even if main UI service is down
- Can be deployed independently

### Backend Endpoints

- `GET /` - Web UI
- `GET /api/status` - All services status
- `POST /api/build/tests` - Run Maven tests
- `POST /api/build/package` - Build Maven packages
- `POST /api/build/infra` - Build K8s infrastructure
- `POST /api/start/local` - Start services locally with port-forwards
- `POST /api/start/k8s` - Deploy to Kubernetes
- `POST /api/stop` - Stop all services
- `GET /api/health/<service>` - Health check (ui/manager/keycloak)
- `GET /api/logs/<service>?lines=200` - Get service logs
- `GET /api/ports` - List listening ports

## Usage Examples

### Check Service Status
```bash
curl http://localhost:9090/api/status | jq .
```

### Start Services Locally
```bash
curl -X POST http://localhost:9090/api/start/local | jq .
```

### View UI Service Logs
```bash
curl http://localhost:9090/api/logs/ui?lines=50 | jq .logs
```

### Build and Package
```bash
curl -X POST http://localhost:9090/api/build/package | jq .
```

## File Structure

```
dev-dashboard/
├── app.py                 # Flask web server
├── services.py           # Service management logic
├── requirements.txt      # Python dependencies
├── templates/
│   └── index.html        # Web UI
├── static/
│   └── style.css         # CSS styling
└── README.md             # This file
```

## Reused Code

The `services.py` module reuses logic from `scripts/tui.py`:
- Process management (start/stop/health-check)
- Port-forwarding logic
- Log tailing
- Shell command execution

This ensures consistency between the TUI and web dashboard.

## Development

To modify the UI, edit:
- `templates/index.html` - HTML structure
- `static/style.css` - Styling
- `app.py` - Backend endpoints

## Troubleshooting

### Port 9090 already in use
```bash
# Find and kill the process
lsof -i :9090
kill -9 <PID>
```

### Keycloak port-forward not starting
```bash
# Ensure kubectl is configured
kubectl cluster-info
kubectl get namespace mapreduce
```

### Services won't start
```bash
# Check if JAR files exist
ls ui-service/target/ui-service-*.jar
ls manager-service/target/manager-service-*.jar
```

## Integration with Main UI

The dev dashboard is **completely independent** from the main UI service:

- Main UI: `http://localhost:8080` - Production MapReduce application with auth
- Dev Dashboard: `http://localhost:9090` - Development tool for managing services

You can click "Main App" in the dev dashboard footer to access the main UI service once it's running.
