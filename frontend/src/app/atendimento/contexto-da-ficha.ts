import { HttpContext } from '@angular/common/http';
import { InjectionToken, Signal } from '@angular/core';
import { Numero } from '../core/api';

// Spec O, O4: as telas de Atendimento (lista e conversa) e a Visão geral (Indicadores) são as mesmas no menu e na ficha de um cliente. Na ficha, quem as hospeda provê este contexto: os pedidos
// vão com o token do acesso da equipe ao cliente (F4), os números são os do cliente, os links levam para as abas da ficha (`base`) e nada que escreva fica disponível (o acesso da aba é só de ver).
// Sem o contexto, as telas são as de sempre.
export interface ContextoDaFicha {
  readonly clienteId: Signal<number | null>;
  // O contexto HTTP com o token do acesso vigente (falha se o acesso ainda não abriu: nunca cai no token da equipe)
  httpContext(): HttpContext;
  readonly numeros: Signal<Numero[]>;
  // O caminho da aba Conversas da ficha: o link de uma conversa é [...base, conversaId]
  readonly baseDasConversas: Signal<(string | number)[]>;
}

export const CONTEXTO_DA_FICHA = new InjectionToken<ContextoDaFicha>('ContextoDaFicha');
