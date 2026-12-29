// Pi skips aborted/error assistants when serializing history, but can leave
// their tool outputs behind. Pair the final wire IDs (not Pi's id|itemId).
// Never rewrite persisted messages or turn untrusted tool text into a prompt.
export function repairResponsesInput(body: Record<string, unknown>): Record<string, unknown> {
  const input = body.input;
  if (!Array.isArray(input) || body.previous_response_id || body.conversation) return body;
  // Server-side references can supply calls that are not in this request.
  if (input.some(item => item?.type === "item_reference")) return body;

  const functions = new Set<string>();
  const custom = new Set<string>();
  const repaired = input.filter(item => {
    const id = item?.call_id;
    switch (item?.type) {
      case "function_call":
        if (typeof id === "string" && id) functions.add(id);
        return true;
      case "custom_tool_call":
        if (typeof id === "string" && id) custom.add(id);
        return true;
      case "function_call_output": return functions.delete(id);
      case "custom_tool_call_output": return custom.delete(id);
      default: return true;
    }
  });
  return repaired.length === input.length ? body : { ...body, input: repaired };
}
