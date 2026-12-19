import os

# Checkpoints will hold untrusted retrieved content, so only known types may be
# deserialized (ADR-002, D-04). LangGraph reads this when it is imported.
os.environ.setdefault("LANGGRAPH_STRICT_MSGPACK", "true")
