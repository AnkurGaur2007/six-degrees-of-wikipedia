// Thin fetch wrappers over the local JSON API: every call unwraps {ok,data} or throws ApiError.

export class ApiError extends Error {
  constructor(code, message, details, status) {
    super(message || code);
    this.name = "ApiError";
    this.code = code;
    this.details = details || null;
    this.status = status || 0;
  }
}

async function request(path, options = {}) {
  let response;
  try {
    response = await fetch(path, {
      headers: { Accept: "application/json", ...(options.headers || {}) },
      ...options,
    });
  } catch (cause) {
    throw new ApiError("NETWORK_ERROR", "the local server did not answer", null, 0);
  }
  let payload = null;
  try {
    payload = await response.json();
  } catch (cause) {
    payload = null;
  }
  if (!response.ok || !payload || payload.ok !== true) {
    const error = (payload && payload.error) || {};
    throw new ApiError(
      error.code || "HTTP_ERROR",
      error.message || `request failed with status ${response.status}`,
      error.details || null,
      response.status
    );
  }
  return payload.data;
}

export const getInfo = () => request("/api/info");
export const getShowcase = () => request("/api/showcase");

export const solve = (body) =>
  request("/api/solve", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });

export const randomPair = (distance = "any") =>
  request(`/api/random-pair?distance=${encodeURIComponent(String(distance))}`);

let suggestController = null;

export async function suggest(query, limit = 6) {
  const q = String(query || "").trim();
  if (q.length < 1 || q.length > 100) return [];
  if (suggestController) suggestController.abort();
  suggestController = new AbortController();
  const controller = suggestController;
  try {
    return await request(`/api/suggest?q=${encodeURIComponent(q)}&limit=${limit}`, {
      signal: controller.signal,
    });
  } catch (error) {
    if (error.name === "AbortError") return [];
    throw error;
  } finally {
    if (suggestController === controller) suggestController = null;
  }
}
