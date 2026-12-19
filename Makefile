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
	python3 scripts/ce_harness.py validate
	python3 scripts/ce_harness.py migrations
	python3 scripts/ce_harness.py doctor
	python3 scripts/scan_secrets.py
	python3 scripts/scan_dependencies.py --refresh-db
	$(MAKE) secret-check

.PHONY: secret-check
secret-check:
	python3 scripts/gitleaks_tool.py
	python3 -m unittest discover -s scripts/security_checks -p 'test_*.py' -v
	python3 scripts/scan_git_secrets.py
