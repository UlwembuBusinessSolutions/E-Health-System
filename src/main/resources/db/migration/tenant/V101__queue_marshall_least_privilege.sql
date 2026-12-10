-- FR-018 Queue Marshal account: a marshal needs queue operations only.
-- Remove the extra appointment and patient-record permissions that V12
-- granted to the role. RECQ:MANAGE is a superset of RECQ:VIEW in
-- PermissionService, so it is the only permission this role needs.
DELETE FROM role_permissions rp
USING roles r, permissions p
WHERE rp.role_id = r.id
  AND rp.permission_id = p.id
  AND r.name = 'Queue Marshall'
  AND p.code <> 'RECQ:MANAGE';

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.name = 'Queue Marshall'
  AND p.code = 'RECQ:MANAGE'
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions existing
      WHERE existing.role_id = r.id AND existing.permission_id = p.id
  );
