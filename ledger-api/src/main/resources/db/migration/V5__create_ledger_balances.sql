-- 계정별 잔액 (전기). 분개를 기록하는 트랜잭션에서 같이 갱신한다.
-- balance 는 계정의 정상 잔액 방향 기준: DEBIT 계정 = 차변 - 대변, CREDIT 계정 = 대변 - 차변.
-- version 은 잔액이 바뀐 횟수 (전기는 원자적 UPDATE 로 하므로 낙관적 잠금에 쓰지 않는다).
CREATE TABLE ledger_balances (
    account_id BIGINT PRIMARY KEY,
    debit_total BIGINT NOT NULL DEFAULT 0,
    credit_total BIGINT NOT NULL DEFAULT 0,
    balance BIGINT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    FOREIGN KEY (account_id) REFERENCES ledger_accounts(account_id)
);

-- 기존 계정은 지금까지의 분개로 채운다 (분개가 없으면 0). version 은 반영된 분개 수.
INSERT INTO ledger_balances (account_id, debit_total, credit_total, balance, version)
SELECT a.account_id,
       COALESCE(SUM(e.amount) FILTER (WHERE e.direction = 'DEBIT'), 0),
       COALESCE(SUM(e.amount) FILTER (WHERE e.direction = 'CREDIT'), 0),
       CASE a.normal_balance
           WHEN 'DEBIT' THEN COALESCE(SUM(CASE e.direction WHEN 'DEBIT' THEN e.amount ELSE -e.amount END), 0)
           ELSE              COALESCE(SUM(CASE e.direction WHEN 'CREDIT' THEN e.amount ELSE -e.amount END), 0)
       END,
       COUNT(e.entry_id)
FROM ledger_accounts a
LEFT JOIN ledger_entries e ON e.account_id = a.account_id
GROUP BY a.account_id;
