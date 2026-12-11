COMPOSE := docker compose
OBS     := $(COMPOSE) --profile observability

.PHONY: up up-obs down clean logs ps db db-order db-ledger refresh wait

## 기본 프로파일 기동 후 헬스 체크 대기
up:
	$(COMPOSE) up -d --build
	@$(MAKE) --no-print-directory wait

## 관측성 프로파일 포함 기동
up-obs:
	$(OBS) up -d --build
	@$(MAKE) --no-print-directory wait
	@echo "Grafana    : http://localhost:3000"
	@echo "Prometheus : http://localhost:9090"

down:
	$(OBS) down

clean:
	$(OBS) down -v

logs:
	$(COMPOSE) logs -f $(s)

ps:
	$(COMPOSE) ps

db:
	$(COMPOSE) exec member-db psql -U member -d member

db-order:
	$(COMPOSE) exec order-db psql -U order -d order

db-ledger:
	$(COMPOSE) exec ledger-db psql -U ledger -d ledger

## make refresh            → 전체 서비스 갱신
## make refresh s=member-service → 해당 서비스만
refresh:
	@if [ -n "$(s)" ]; then \
		curl -s -o /dev/null -w 'busrefresh/$(s):** -> %{http_code}\n' -X POST 'http://localhost:8888/actuator/busrefresh/$(s):**'; \
	else \
		curl -s -o /dev/null -w 'busrefresh -> %{http_code}\n' -X POST http://localhost:8888/actuator/busrefresh; \
	fi

# ── 대기: 최대 60회 × 2초 ──
define wait_up
	@printf 'waiting for %-15s' "$(1)"; \
	for i in $$(seq 1 60); do \
		if curl -fs $(2) | grep -q '"UP"'; then echo ' UP'; exit 0; fi; \
		printf '.'; sleep 2; \
	done; \
	echo ' FAILED'; echo "확인: make logs s=$(1)"; exit 1
endef

# ── Consul passing 대기: $(1)=Consul 서비스명, $(2)=compose 서비스명 ──
define wait_passing
	@printf 'waiting for %-15s' "consul $(1)"; \
	for i in $$(seq 1 60); do \
		if curl -fs 'http://localhost:8500/v1/health/service/$(1)?passing=true' | grep -q '"ServiceName"'; then echo ' OK'; exit 0; fi; \
		printf '.'; sleep 2; \
	done; \
	echo ' FAILED'; echo "확인: make logs s=$(2)"; exit 1
endef

# ── HTTP 200 대기: $(1)=이름, $(2)=URL ──
define wait_ok
	@printf 'waiting for %-15s' "$(1)"; \
	for i in $$(seq 1 60); do \
		if curl -fs -o /dev/null $(2); then echo ' OK'; exit 0; fi; \
		printf '.'; sleep 2; \
	done; \
	echo ' FAILED'; echo "확인: make logs s=$(1)"; exit 1
endef

wait:
	$(call wait_up,config-service,http://localhost:8888/actuator/health)
	$(call wait_up,member-api,http://localhost:8081/actuator/health)
	$(call wait_up,order-api,http://localhost:8082/actuator/health)
	$(call wait_up,ledger-api,http://localhost:8083/actuator/health)
	$(call wait_up,gateway,http://localhost:8080/actuator/health)
	$(call wait_passing,member-service,member-api)
	$(call wait_passing,order-service,order-api)
	$(call wait_passing,ledger-service,ledger-api)
	$(call wait_ok,dashboard,http://localhost:3001)
	@echo "Dashboard  : http://localhost:3001"
