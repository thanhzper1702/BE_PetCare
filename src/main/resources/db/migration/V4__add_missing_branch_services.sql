-- PetCare O2O - Add 8 missing branch_services mappings (srv_cat_groom & srv_puppy_first for all 4 branches)
-- Kept in V4 migration to preserve Flyway checksum integrity of already-applied V2 migration.

INSERT INTO branch_services (branch_id, service_id)
SELECT b.id, s.id
FROM branches b
JOIN pet_services s ON s.code IN ('srv_cat_groom', 'srv_puppy_first')
WHERE b.code IN ('br_q1', 'br_pn', 'br_td', 'br_cg')
  AND NOT EXISTS (
    SELECT 1
    FROM branch_services bs
    WHERE bs.branch_id = b.id AND bs.service_id = s.id
  );
