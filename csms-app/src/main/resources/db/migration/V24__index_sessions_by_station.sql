-- The API lists the sessions of a station newest first, a page at a time (docs/adr/0028). The
-- index serves the filter and the order together, so a page is one range scan, read backwards.
create index charging_session_station_newest on charging_session (station_id, transaction_id);
