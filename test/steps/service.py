"""The service of a scenario: the Background, and BS-15's restart (FS-15; FUNCTIONAL-SPECS.md,
"Starting the service, with no phone").

- **"A panorama serving on a fresh state directory"** was started before the scenario
  (environment.py, support/world.py). This step fails with what kept it from starting, which is
  how every scenario fails until the batch is built; it then adds the connections with `panorama
  connection add`, while the service runs, and keeps the token each wrote. Against the phone
  (FS-17) the service was reset before the scenario, and the connections are added through the
  person's side, `POST /person/connections/<name>`, each with the token that answers.
- **"Stopped and started"** is SIGTERM, which must end the service within 5 seconds, and
  `panorama serve` again on the same directory. Its addresses are read anew: the ports are
  the system's to choose. The connections' tokens are those made before.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from behave import given, when  # noqa: E402

from support import types  # noqa: E402,F401


@given('a panorama serving on a fresh state directory, with the connections "{a:Name}" and "{b:Name}"')
def serving(context, a, b):
    w = context.world
    w.started()
    for name in (a, b):
        w.add_connection(name)


@when('the service is stopped and started on the same state directory')
def stopped_and_started(context):
    context.world.restart()
