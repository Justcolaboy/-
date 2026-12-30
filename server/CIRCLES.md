# Learning circles local development

Set BOARDNOTE_CIRCLES_DB to an absolute SQLite file path in an existing writable
directory before starting the WSGI gateway. Without it all circle routes return
503. Use a dedicated persistent volume for any future deployment. Do not point
at an ephemeral serverless directory. This feature has not been deployed.

From the repository root run:

    python -m unittest server.test_circles server.test_note_ai_gateway server.test_competition_recycle

POST /api/circles/session accepts nickname and returns a bearer token. This
anonymous development identity is retained by the client. POST /api/circles
accepts name and returns id, name and invite. POST /api/circles/join accepts
invite. GET /api/circles lists memberships; invite is null for non-owners.

Authenticated members can GET or POST /api/circles/{id}/posts. POST accepts
body, optional summary, points (text and optional normalized four-corner polygon),
and optional base64 JPEG image. GET accepts offset and returns posts and
next_offset. GET /api/circles/{id}/posts/{post}/image returns JPEG bytes.
GET or POST the comments suffix to read or add text. DELETE the post as its
author to remove its content, image and comments. All requests except session
require Authorization: Bearer TOKEN. No tokens or invites should be logged.

Limits include 6 MiB request bodies, 4 MiB JPEGs, bounded text fields, 100
registrations per hour, 1000 circles and 1000 posts per circle. Deployments
require independent review of identity verification, abuse controls, backups,
transport security and storage retention.
