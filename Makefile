COMPOSE := docker compose
OBS     := $(COMPOSE) --profile observability

.PHONY: up up-obs down clean logs ps db refresh wait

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

wait:
	$(call wait_up,config-service,http://localhost:8888/actuator/health)
	$(call wait_up,member-api,http://localhost:8081/actuator/health)
	$(call wait_up,gateway,http://localhost:8080/actuator/health)
	@printf 'waiting for %-15s' "consul passing"; \
	for i in $$(seq 1 60); do \
		if curl -fs 'http://localhost:8500/v1/health/service/member-service?passing=true' | grep -q '"ServiceName"'; then echo ' OK'; exit 0; fi; \
		printf '.'; sleep 2; \
	done; \
	echo ' FAILED'; echo "확인: make logs s=member-api"; exit 1
