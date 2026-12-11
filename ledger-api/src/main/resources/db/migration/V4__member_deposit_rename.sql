-- 회원 계정을 판매 대금(구매확정)과 환불(계좌이체 결제 후 취소)을 함께 쌓는 '회원 예치금'으로 쓴다.
UPDATE ledger_accounts
SET account_name = '회원 예치금 (회원 #' || owner_id || ')'
WHERE owner_type = 'MEMBER';
