# Honor an explicitly selected JDK; use the old local installation only if present.
ifeq ($(strip $(JAVA_HOME)),)
ifneq ($(wildcard $(CURDIR)/.jdks/jdk-17.0.14+7/Contents/Home/bin/java),)
export JAVA_HOME := $(CURDIR)/.jdks/jdk-17.0.14+7/Contents/Home
endif
endif
ifneq ($(strip $(JAVA_HOME)),)
export PATH := $(JAVA_HOME)/bin:$(PATH)
endif

.DEFAULT_GOAL := build-all
PYTHON ?= python3
.PHONY: harness-check harness-doctor
harness-check:
	$(PYTHON) -m unittest discover -s scripts/tests -v
	$(PYTHON) scripts/ce_harness.py validate
	$(PYTHON) scripts/ce_harness.py migrations --canonical
	git diff --check

harness-doctor:
	$(PYTHON) scripts/ce_harness.py doctor

.PHONY: build-all test-all start-infra stop-infra start-apps stop-apps start-console build-console clean

build-all:
	./mvnw clean package -DskipTests

test-all:
	./mvnw clean verify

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
