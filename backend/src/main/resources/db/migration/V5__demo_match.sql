-- The always-live demo match. Teams and players are fictional.
INSERT INTO matches (id, title, venue, team_a, team_b, overs_per_innings, status, simulated)
VALUES ('demo', 'Himalayan Hawks v Coastal Cobras', 'Simulated Stadium', 'Himalayan Hawks', 'Coastal Cobras', 20, 'LIVE', TRUE);

-- Numbers 7 to 11 are the five bowlers.
INSERT INTO players (match_id, team, name, batting_order, bowler)
SELECT 'demo', t.team, p.name, p.ord, p.ord >= 7
FROM (VALUES
        ('Himalayan Hawks', ARRAY['Arin Vale','Dev Marlow','Kiran Frost','Samir Oakes','Nabin Hollow','Ravi Thorne',
                                  'Tashi Brook','Milan Stone','Omi Larch','Bikal Reed','Suraj Flint']),
        ('Coastal Cobras',  ARRAY['Neel Harbour','Zain Tidewell','Ishan Shoals','Rohan Pike','Farid Gale','Vikram Quay',
                                  'Jai Coral','Imran Drift','Tej Anchor','Manu Reef','Lalit Buoy'])
     ) AS t (team, names)
CROSS JOIN LATERAL unnest(t.names) WITH ORDINALITY AS p (name, ord);

INSERT INTO innings (match_id, innings_number, batting_team, bowling_team, status, striker_id, non_striker_id)
SELECT 'demo', 1, 'Himalayan Hawks', 'Coastal Cobras', 'LIVE', s.id, n.id
FROM players s
JOIN players n ON n.match_id = s.match_id AND n.team = s.team AND n.batting_order = 2
WHERE s.match_id = 'demo' AND s.team = 'Himalayan Hawks' AND s.batting_order = 1;
