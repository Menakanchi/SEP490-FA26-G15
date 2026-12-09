.PHONY: run test test-worker test-mobo lint lint-mobo frontend check clean

# Backend một mình (Spring Boot, cổng 8001, đọc .env ở thư mục gốc). Cả hệ thống (MySQL, Redis,
# backend :8001, frontend :3000) trên Windows: scripts\dev-up.cmd.
run:
	./mvnw spring-boot:run

# Cùng bốn cổng với .github/workflows/ci.yml. Test Java, worker và mobo không cần Docker.
MOBO_PY := $(if $(wildcard mobo/.venv/bin/python),mobo/.venv/bin/python,$(if $(wildcard mobo/.venv/Scripts/python.exe),mobo/.venv/Scripts/python.exe,python))

test:
	./mvnw -B clean test

test-worker:
	python -m pytest worker/tests -q

test-mobo:
	$(MOBO_PY) -m pytest mobo/tests -q

lint:
	python -m ruff check worker

lint-mobo:
	$(MOBO_PY) -m ruff check mobo

frontend:
	cd frontend && npm run lint && npx tsc --noEmit && npx next build

check: test test-worker lint test-mobo lint-mobo frontend

clean:
	./mvnw -q clean
	find . -type d -name __pycache__ -not -path './frontend/*' -exec rm -rf {} +
	find . -type d -name .pytest_cache -exec rm -rf {} +
	find . -type d -name .ruff_cache -exec rm -rf {} +
