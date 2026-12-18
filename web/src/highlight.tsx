import type { ReactNode } from 'react';

/**
 * O servidor marca o termo encontrado com \u0002 (início) e \u0003 (fim). Aqui viram
 * <mark>. Montamos elementos React (o texto continua escapado); nada de
 * dangerouslySetInnerHTML com texto vindo do documento.
 */
export function highlight(text: string): ReactNode[] {
  return text.split(/\u0002([^\u0003]*)\u0003/).map((part, i) => (i % 2 === 1 ? <mark key={i}>{part}</mark> : part));
}
