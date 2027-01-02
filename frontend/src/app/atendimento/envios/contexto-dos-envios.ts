import { HttpContext } from '@angular/common/http';
import { InjectionToken, Signal } from '@angular/core';
import { Numero } from '../../core/api';

// Spec O, O5: as telas do envio em massa (lista, novo, detalhe) são as mesmas no menu da operação, no painel do cliente e na aba Envio em massa da ficha. Quem as hospeda provê este contexto:
// a base das rotas (os links e a navegação saem dela), a base da rota da conversa (nula = sem o link "Ver conversa") e, na ficha, o token do acesso da equipe ao cliente (F4), os números do
// cliente e se o acesso permite editar. Sem o contexto, as telas são as de sempre (`/atendimento/envios`).
export interface ContextoDosEnvios {
  readonly base: string;
  readonly conversas: string | null;
  // Spec U5, U26: na ficha o título da página é o da aba ("Envio em massa"); a lista não repete o h1
  readonly semTituloNaLista?: boolean;
  // Spec UXC1: só o portal do cliente troca a tabela por lista no celular
  readonly listaNoCelular?: boolean;
  // O contexto HTTP com o token do acesso vigente (só na ficha: muda quando a equipe passa a editar)
  httpContext?(): HttpContext;
  readonly podeEditar?: Signal<boolean>;
  readonly numeros?: Signal<Numero[]>;
  readonly carregandoNumeros?: Signal<boolean>;
  carregarNumeros?(): void;
}

export const BASE_DOS_ENVIOS = '/atendimento/envios';
export const BASE_DAS_CONVERSAS = '/atendimento';

export const CONTEXTO_DOS_ENVIOS = new InjectionToken<ContextoDosEnvios>('ContextoDosEnvios');
