/** ProblemDetail from the backend, or a synthetic one when no response arrived. */
export class ApiProblem extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    readonly detail: string,
  ) {
    super(`${status} ${code}${detail ? `: ${detail}` : ''}`);
  }

  /** No response (offline, timeout) or the server/gateway couldn't answer: outcome unknown, safe to retry. */
  get transient(): boolean {
    return this.status === 0 || this.status === 429 || this.status >= 500;
  }

  static network(detail: string): ApiProblem {
    return new ApiProblem(0, 'NETWORK_ERROR', detail);
  }
}
