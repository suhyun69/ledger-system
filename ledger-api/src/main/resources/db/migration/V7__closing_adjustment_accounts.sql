-- 결산 정리 분개(ADJUSTING_ENTRY)와 재무제표에 쓰는 계정.
-- 1119 대손충당금은 자산의 차감 계정이라 정상 잔액이 대변이다 (재무상태표에서 미수금에서 뺀다).
INSERT INTO ledger_accounts (account_code, account_name, account_type, normal_balance) VALUES
    ('1119', '대손충당금', 'ASSET', 'CREDIT'),
    ('1150', '미수수익', 'ASSET', 'DEBIT'),
    ('1160', '선급비용', 'ASSET', 'DEBIT'),
    ('2200', '미지급비용', 'LIABILITY', 'CREDIT'),
    ('2300', '선수수익', 'LIABILITY', 'CREDIT'),
    ('3100', '이익잉여금', 'EQUITY', 'CREDIT'),
    ('5100', '지급수수료', 'EXPENSE', 'DEBIT'),
    ('5200', '대손상각비', 'EXPENSE', 'DEBIT');

INSERT INTO ledger_balances (account_id)
SELECT account_id FROM ledger_accounts WHERE account_code IN ('1119', '1150', '1160', '2200', '2300', '3100', '5100', '5200');

-- 결산 정리 분개의 메모 (다른 이벤트는 비워 둔다)
ALTER TABLE ledger_transactions ADD COLUMN memo VARCHAR(200);
