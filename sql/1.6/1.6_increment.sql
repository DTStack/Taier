-- KingbaseES8 (40): extend only the standard SYNC field conditions.
-- Safe to reapply. Keep custom fields and unrelated task templates intact.
UPDATE dict
SET dict_value = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(dict_value,
    '"field":"form.sourceMap.type","isNot":true,"value":"2,4"',
    '"field":"form.sourceMap.type","isNot":true,"value":"2,4,40"'),
    '"field":"form.sourceMap.type","isNot":true,"value":"1,2,3,4,7,8,25,27,45,50"',
    '"field":"form.sourceMap.type","isNot":true,"value":"1,2,3,4,7,8,25,27,45,50,40"'),
    '"field":"form.sourceMap.type","isNot":true,"value":"1,2,3,4,25"',
    '"field":"form.sourceMap.type","isNot":true,"value":"1,2,3,4,25,40"'),
    '"field":"form.targetMap.type","isNot":true,"value":"2,4,64"',
    '"field":"form.targetMap.type","isNot":true,"value":"2,4,64,40"'),
    '"field":"form.targetMap.type","isNot":true,"value":"1,2,3,4,7,8,25,27,45,50,64"',
    '"field":"form.targetMap.type","isNot":true,"value":"1,2,3,4,7,8,25,27,45,50,64,40"'),
    '"field":"form.targetMap.type","isNot":true,"value":"1,2,3,4,25,64"',
    '"field":"form.targetMap.type","isNot":true,"value":"1,2,3,4,25,64,40"'),
    '"field":"form.targetMap.type","isNot":true,"value":"2,4,6,7,9,25,27,45,50"',
    '"field":"form.targetMap.type","isNot":true,"value":"2,4,6,7,9,25,27,45,50,40"')
WHERE dict_code = 'SYNC' AND type = 17 AND is_deleted = 0;
