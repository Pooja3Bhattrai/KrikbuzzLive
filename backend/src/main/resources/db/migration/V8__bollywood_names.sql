-- New names for the demo match, which already has a history. Players keep their ids, so every ball, score and statistic
-- stays with the same player. The names are those of film actors; what happens in the match is simulated.

-- First the match row: the simulator locks it for every ball, so no ball is scored while the names change.
UPDATE matches SET title = 'Dhurandhar v King', team_a = 'Dhurandhar', team_b = 'King' WHERE id = 'demo';

CREATE TEMPORARY TABLE new_names AS
SELECT p.id, p.name AS old_name, n.name AS new_name, t.old_team, t.new_team
FROM (VALUES
        ('Himalayan Hawks', 'Dhurandhar', ARRAY['Ranveer Singh','Ajay Devgn','Hrithik Roshan','Ranbir Kapoor','Vicky Kaushal',
                                                'Varun Dhawan','Sanjay Dutt','Arjun Rampal','Suniel Shetty','Bobby Deol',
                                                'Pankaj Tripathi']),
        ('Coastal Cobras',  'King',       ARRAY['Shah Rukh Khan','Abhishek Bachchan','Akshay Kumar','Kartik Aaryan',
                                                'Sidharth Malhotra','Rajkummar Rao','Jackie Shroff','Manoj Bajpayee',
                                                'Nawazuddin Siddiqui','Emraan Hashmi','John Abraham'])
     ) AS t (old_team, new_team, names)
CROSS JOIN LATERAL unnest(t.names) WITH ORDINALITY AS n (name, ord)
JOIN players p ON p.match_id = 'demo' AND p.team = t.old_team AND p.batting_order = n.ord;

UPDATE players p SET name = n.new_name, team = n.new_team FROM new_names n WHERE p.id = n.id;

UPDATE innings i SET batting_team = b.new_team, bowling_team = o.new_team
FROM (SELECT DISTINCT old_team, new_team FROM new_names) b, (SELECT DISTINCT old_team, new_team FROM new_names) o
WHERE i.match_id = 'demo' AND i.batting_team = b.old_team AND i.bowling_team = o.old_team;

-- Stored innings summaries contain the names as text.
DO $$
DECLARE r RECORD;
BEGIN
    FOR r IN SELECT old_name AS old, new_name AS new FROM new_names UNION SELECT old_team, new_team FROM new_names LOOP
        UPDATE match_events SET payload = replace(payload::text, r.old, r.new)::jsonb
        WHERE match_id = 'demo' AND strpos(payload::text, r.old) > 0;
    END LOOP;
END $$;

DROP TABLE new_names;
