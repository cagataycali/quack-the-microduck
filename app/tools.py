"""Strands' `@tool`, for functions that are made anew for every turn."""

from copy import deepcopy

from strands.tools.decorator import DecoratedFunctionTool, FunctionToolMetadata

# What Strands read from a function, by the function's code.
known = {}


def tool(function):
    """Make a function a tool, as Strands' own `tool` does, but read its signature and docstring only once.

    An agent gets its tools anew for every turn, because they hold that turn's peer and duck. Strands builds classes
    from each signature. On the event loop, every duck's watchdog waited for that and for the garbage it left."""
    says = (function.__doc__, function.__defaults__, function.__kwdefaults__, function.__annotations__)
    before = known.get(function.__code__)
    if before is None or before[0] != says:
        metadata = FunctionToolMetadata(function)
        before = known[function.__code__] = says, metadata.extract_metadata(), metadata
        # Strands is done with it, and it would keep the first turn and its fleet alive.
        metadata.func = None
    _, spec, metadata = before
    # Some tools change what they tell the model, each for its own turn.
    return DecoratedFunctionTool(spec["name"], deepcopy(spec), function, metadata)
