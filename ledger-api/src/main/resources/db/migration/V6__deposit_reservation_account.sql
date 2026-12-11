-- 예치금 결제 예약금 (부채): 예치금을 써서 만든 주문의 예치금을 결제완료 전까지 묶어 둔다.
-- 주문 생성 때 회원 예치금 → 2110, 결제완료 때 2110 → 2100 주문결제보관금, 결제 전 취소 때 2110 → 회원 예치금.
INSERT INTO ledger_accounts (account_code, account_name, account_type, normal_balance) VALUES
    ('2110', '예치금 결제 예약금', 'LIABILITY', 'CREDIT');

INSERT INTO ledger_balances (account_id)
SELECT account_id FROM ledger_accounts WHERE account_code = '2110';
