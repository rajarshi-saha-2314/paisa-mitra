import { Alert, Code, Text } from '@mantine/core';
import { describe, isAmbiguous, type Problem } from '../api/problem';

export function ProblemAlert({ problem, title }: { problem: Problem | null; title?: string }) {
  if (!problem) {
    return null;
  }
  const ambiguous = isAmbiguous(problem);
  return (
    <Alert color={ambiguous ? 'orange' : 'red'} title={title ?? (ambiguous ? 'Not confirmed yet' : problem.title)}
      role="alert" variant="light">
      <Text size="sm">{describe(problem)}</Text>
      <Text size="xs" c="dimmed" mt={4}>
        <Code>{problem.code}</Code>
        {problem.status > 0 ? ` · HTTP ${problem.status}` : ''}
      </Text>
    </Alert>
  );
}
