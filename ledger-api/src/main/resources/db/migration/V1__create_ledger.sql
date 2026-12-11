CREATE TABLE ledger_accounts (
    account_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_code VARCHAR(100) NOT NULL UNIQUE,
    account_name VARCHAR(100) NOT NULL,
    -- owner_type VARCHAR(20) NOT NULL,
    -- owner_id BIGINT NOT NULL,
    account_type VARCHAR(20) NOT NULL CHECK (account_type IN ('ASSET', 'LIABILITY', 'REVENUE', 'EXPENSE', 'EQUITY')),
    normal_balance VARCHAR(6) NOT NULL CHECK (normal_balance IN ('DEBIT', 'CREDIT')),
    currency CHAR(3) NOT NULL DEFAULT 'KRW',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE ledger_transactions (
    transaction_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_type VARCHAR(50) NOT NULL,
    event_id VARCHAR(100) NOT NULL,
    reference_id VARCHAR(100) NOT NULL,
    effective_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    UNIQUE (event_type, event_id)
);

CREATE TABLE ledger_entries (
    entry_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transaction_id BIGINT NOT NULL,
    account_id BIGINT NOT NULL,
    direction VARCHAR(6) NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount BIGINT NOT NULL CHECK (amount > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    FOREIGN KEY (transaction_id) REFERENCES ledger_transactions(transaction_id),
    FOREIGN KEY (account_id) REFERENCES ledger_accounts(account_id)
);

CREATE INDEX idx_entries_account ON ledger_entries(account_id, entry_id);
CREATE INDEX idx_entries_transaction ON ledger_entries(transaction_id);
CREATE INDEX idx_transactions_reference ON ledger_transactions(reference_id);

-- 계정과목. 분개 규칙(LedgerEventType)은 account_code 로 계정을 찾는다.
INSERT INTO ledger_accounts (account_code, account_name, account_type, normal_balance)
VALUES ('1111', '카드 매출채권', 'ASSET', 'DEBIT'),
       ('2100', '판매 예수금', 'LIABILITY', 'CREDIT');
