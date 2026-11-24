import { Ajuda } from './ajuda';
import { Apoio } from './apoio';
import { ComoFunciona } from './como-funciona';

export { Ajuda } from './ajuda';
export { Apoio } from './apoio';
export { ComoFunciona } from './como-funciona';
export * from './textos';

// Os três níveis da ajuda.
export const AjudaImports = [Ajuda, Apoio, ComoFunciona] as const;
