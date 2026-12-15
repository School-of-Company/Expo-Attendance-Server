-- 박람회 기능 설정(#287, expo.features의 key → effectiveEnabled). NULL은 아직 받지 못함(필드 없는 예전 메시지·tombstone)이다
ALTER TABLE tb_expo_projection ADD COLUMN features JSONB;
