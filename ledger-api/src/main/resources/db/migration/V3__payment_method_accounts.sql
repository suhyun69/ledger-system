-- 결제수단별 자산 계정. 계좌이체·휴대폰 결제완료 때 차변에 쓴다 (카드는 1111).
-- 1100 보통예금, 1140 선불충전금 관리 자산은 계정만 두고, 아직 쓰는 이벤트는 없다.
INSERT INTO ledger_accounts (account_code, account_name, account_type, normal_balance) VALUES
    ('1100', '보통예금', 'ASSET', 'DEBIT'),
    ('1120', '계좌이체 미수금', 'ASSET', 'DEBIT'),
    ('1130', '휴대폰 결제 미수금', 'ASSET', 'DEBIT'),
    ('1140', '선불충전금 관리 자산', 'ASSET', 'DEBIT');
