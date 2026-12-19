"""Phase 2 walking skeleton: timed steps that prove the lifecycle. No model is called and
nothing is researched."""

import operator
from typing import Annotated, Any, TypedDict

from langgraph.checkpoint.base import BaseCheckpointSaver
from langgraph.graph import END, START, StateGraph
from langgraph.graph.state import CompiledStateGraph

from app.workflows.guard import RunContext

VERSION = "stub-1"
STEPS = (("plan", "PLANNING"), ("retrieve", "RETRIEVING"), ("report", "REPORTING"))


class State(TypedDict):
    steps: Annotated[list[str], operator.add]


def build(
    context: RunContext, checkpointer: BaseCheckpointSaver[str]
) -> CompiledStateGraph[Any, Any, Any, Any]:
    def step(name: str, stage: str) -> Any:
        async def node(state: State) -> State:
            await context.check()
            await context.stage(stage)
            await context.hook(f"before:{name}")
            await context.work()
            await context.confirm()
            return {"steps": [name]}

        return node

    async def finalize(state: State) -> State:
        await context.check()
        await context.stage("FINALIZING")
        await context.hook("before:finalize")
        await context.complete("NO_SOURCES")
        return {"steps": ["finalize"]}

    graph = StateGraph(State)
    previous = START
    for name, stage in STEPS:
        graph.add_node(name, step(name, stage))
        graph.add_edge(previous, name)
        previous = name
    graph.add_node("finalize", finalize)
    graph.add_edge(previous, "finalize")
    graph.add_edge("finalize", END)
    return graph.compile(checkpointer=checkpointer)
