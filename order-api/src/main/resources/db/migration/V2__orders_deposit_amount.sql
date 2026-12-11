-- 주문 생성 때 구매자가 쓰겠다고 한 회원 예치금 (원). 결제 총액 중 이만큼은 예치금, 나머지는 pay_method 로 낸다.
-- 지금은 값만 저장한다: 예치금 잔액 확인과 원장 반영(회원 예치금 차감)은 아직 없다.
ALTER TABLE orders
    ADD COLUMN deposit_amount BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_orders_deposit_amount CHECK (deposit_amount >= 0 AND deposit_amount <= amount + fee);
