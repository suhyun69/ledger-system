-- 인증·인가 제거: 로그인 비밀번호와 역할을 더 이상 저장하지 않는다.
ALTER TABLE member
    DROP COLUMN password,
    DROP COLUMN roles;
