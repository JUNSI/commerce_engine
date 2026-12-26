export JAVA_HOME := $(CURDIR)/.jdks/jdk-17.0.14+7/Contents/Home
export PATH := $(JAVA_HOME)/bin:$(PATH)

.PHONY: build-all test-all start-infra stop-infra start-apps stop-apps start-console build-console clean harness-check

build-all:
	./mvnw clean package -DskipTests

test-all:
	./mvnw test

start-infra:
	docker-compose -f deploy/docker-compose.infra.yml up -d

stop-infra:
	docker-compose -f deploy/docker-compose.infra.yml down

start-apps:
	docker-compose -f deploy/docker-compose.apps.yml up -d

stop-apps:
	docker-compose -f deploy/docker-compose.apps.yml down

build-console:
	cd admin-console && docker build -t deepcommerce/admin-console:0.1.0-SNAPSHOT .

start-console:
	cd admin-console && npm run dev

clean:
	./mvnw clean

harness-check:
	python3 scripts/check_task_ledgers.py
	python3 scripts/check_permission_catalog.py
	python3 scripts/check_transformation_governance.py
	python3 scripts/check_openapi_coverage.py
	python3 scripts/check_contract_compatibility.py
	python3 scripts/check_event_compatibility.py
	node scripts/check-sdk.mjs
	python3 scripts/check_runtime_governance_assets.py
	python3 scripts/check_platform_schema_consistency.py
	python3 scripts/ce_harness.py validate
	python3 scripts/ce_harness.py migrations
	python3 scripts/ce_harness.py doctor
	python3 scripts/scan_secrets.py
	python3 scripts/scan_dependencies.py || true
	python3 scripts/gitleaks_tool.py || true
