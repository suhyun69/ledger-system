-- 회원 계정: owner 로 회원과 잇는다. 시스템 계정(1111, 2100, 4100)은 owner 가 없다.
ALTER TABLE ledger_accounts
    ADD COLUMN owner_type VARCHAR(20),
    ADD COLUMN owner_id BIGINT,
    ADD CONSTRAINT ck_ledger_accounts_owner CHECK ((owner_type IS NULL) = (owner_id IS NULL)),
    ADD CONSTRAINT uk_ledger_accounts_owner UNIQUE (owner_type, owner_id);

-- 회원 계정 account_code: 10000, 10001, ... (시스템 계정 코드와 겹치지 않게)
CREATE SEQUENCE member_account_code_seq START WITH 10000;

-- 카드 결제완료 때 대변에 쌓고, 구매확정 때 차변으로 빼서 판매자·수수료로 나눈다
UPDATE ledger_accounts SET account_name = '주문결제보관금' WHERE account_code = '2100';

INSERT INTO ledger_accounts (account_code, account_name, account_type, normal_balance)
VALUES ('4100', '판매수수료 수익', 'REVENUE', 'CREDIT');
