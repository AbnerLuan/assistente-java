import { HttpContext } from '@angular/common/http';
import { InjectionToken, Signal } from '@angular/core';
import { Numero } from '../core/api';

// Spec O, O2: a tela de Sugestões da IA (SombraPage) é a mesma no menu e na aba Qualidade da IA da ficha do cliente. Na ficha, quem a hospeda provê este contexto: os pedidos vão com
// o token do acesso da equipe ao cliente (F4), a lista de números é a do cliente e a avaliação só vale com o acesso de editar. Sem o contexto, a tela é a de sempre.
export interface ContextoDaSombra {
  readonly clienteId: Signal<number | null>;
  // O contexto HTTP com o token do acesso vigente (muda quando a equipe passa a editar)
  httpContext(): HttpContext;
  readonly numeros: Signal<Numero[]>;
  readonly podeEditar: Signal<boolean>;
}

export const CONTEXTO_DA_SOMBRA = new InjectionToken<ContextoDaSombra>('ContextoDaSombra');
