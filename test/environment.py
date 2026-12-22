"""behave's hooks for part 1: a panorama of its own for each scenario (support/world.py).

The service is started here, before the scenario, and stopped after it, its state directory
removed. What kept it from starting is not raised here: the scenario's first step, "a panorama
serving on a fresh state directory", fails with it, so that with no `panorama` built every
scenario fails for that reason, and none errors.

Against the phone (FS-17: `PANORAMA_ENDPOINT`, `PANORAMA_PERSON` and `PANORAMA_PERSON_TOKEN` set,
and nothing else given) nothing is started: before each scenario the service there is reset
through the person's side, and the Background adds the scenario's connections there (FS-30). Such a
run erases everything that service holds, and is run one scenario at a time. The scenarios of
ON_THE_SERVICE_ALONE are skipped with their reason: they restart the service, run a command of
`panorama` or read the state directory.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from support.world import World  # noqa: E402

ON_THE_SERVICE_ALONE = {
    "BS-2": "it reads the state directory",
    "BS-3": "it runs the command `panorama connection remove`",
    "BS-14": "it reads the state directory",
    "BS-15": "it restarts the service",
}


def before_scenario(context, scenario):
    context.world = World()
    if "part-1" not in scenario.effective_tags:
        return
    if context.world.external:
        for tag, why in ON_THE_SERVICE_ALONE.items():
            if tag in scenario.effective_tags:
                scenario.skip(f"not run against a panorama that was not started here: {why}")
                return
    context.world.start()


def after_scenario(context, scenario):
    world = getattr(context, "world", None)
    if world is not None:
        world.close()
