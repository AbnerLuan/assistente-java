import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { LinhaAuditoria, PaginaAuditoria } from '../core/api';

// Spec 13: a auditoria das escritas no painel. Só o administrador chega a esta rota.
export interface FiltroAuditoria {
  // 'master', o id do usuário ou '' (todos).
  usuario: string;
  desde: string;
  ate: string;
  // Spec O, O6: só para a equipe: a auditoria de um cliente (o servidor recusa a quem não é membro da equipe). Nulo/ausente = a da instalação
  clienteId?: number | null;
}

@Injectable({ providedIn: 'root' })
export class AuditoriaService {
  private readonly http = inject(HttpClient);

  pagina(filtro: FiltroAuditoria, antesDe: number | null = null): Observable<PaginaAuditoria> {
    let params: Record<string, string> = {};
    if (filtro.usuario) params = { ...params, usuario: filtro.usuario };
    if (filtro.desde) params = { ...params, desde: filtro.desde };
    if (filtro.ate) params = { ...params, ate: filtro.ate };
    if (antesDe !== null) params = { ...params, antes_de: String(antesDe) };
    // Spec O, O6: o cliente escolhido vai no caminho da rota da equipe, nunca como parâmetro
    const url = filtro.clienteId ? `/api/equipe/clientes/${filtro.clienteId}/auditoria` : '/api/auditoria';
    return this.http.get<PaginaAuditoria>(url, { params });
  }
}

// O que a linha da auditoria diz, em vez do método e do modelo da rota.
const ACOES: Record<string, string> = {
  'GET /api/logs': 'Leu os logs do servidor',
  'POST /api/auth/passe': 'Passou para o outro painel',
  'POST /api/auth/senha': 'Trocou a própria senha',
  'POST /api/usuarios': 'Criou um usuário',
  'PUT /api/usuarios/{id}': 'Alterou um usuário',
  'DELETE /api/usuarios/{id}': 'Excluiu um usuário',
  'POST /api/usuarios/{id}/senha': 'Redefiniu a senha de um usuário',
  'POST /api/numeros': 'Cadastrou um número',
  'POST /api/numeros/conectar-novo': 'Conectou um número novo',
  'PATCH /api/numeros/{id}': 'Alterou um número',
  'POST /api/numeros/{id}/sincronizar-webhook': 'Sincronizou o webhook de um número',
  'POST /api/numeros/{id}/desconectar': 'Desconectou um número',
  'POST /api/numeros/{id}/reconectar': 'Reconectou um número',
  'DELETE /api/numeros/{id}': 'Excluiu um número',
  'POST /api/conversas': 'Cadastrou uma conversa',
  'PUT /api/conversas/{id}': 'Alterou uma conversa',
  'DELETE /api/conversas/{id}': 'Apagou uma conversa',
  'PUT /api/conversas/{id}/destino': 'Mudou o destino de uma conversa',
  'POST /api/conversas/{id}/limpar': 'Limpou o contexto de uma conversa',
  'POST /api/conversas/{id}/fatos': 'Adicionou um fato',
  'DELETE /api/conversas/{id}/fatos/{fato_id}': 'Apagou um fato',
  'PUT /api/conversas/{id}/perfil': 'Alterou o perfil de uma conversa',
  'PUT /api/conversas/{id}/resumo': 'Alterou o resumo de uma conversa',
  'DELETE /api/conversas/{id}/resumo': 'Apagou o resumo de uma conversa',
  'POST /api/agentes': 'Criou um agente',
  'PUT /api/agentes/{id}': 'Alterou um agente',
  'DELETE /api/agentes/{id}': 'Apagou um agente',
  'POST /api/agentes/{id}/duplicar': 'Duplicou um agente',
  'POST /api/servicos': 'Criou um serviço',
  'PUT /api/servicos/{id}': 'Alterou um serviço',
  'DELETE /api/servicos/{id}': 'Apagou um serviço',
  'POST /api/servicos/{id}/testar': 'Testou um serviço',
  'POST /api/admins': 'Adicionou um admin do WhatsApp',
  'DELETE /api/admins/{jid}': 'Removeu um admin do WhatsApp',
  'POST /api/atendimento/conversas/{conversa_id}/estado': 'Mudou o estado de uma conversa',
  'POST /api/atendimento/sugestoes/{pedido_id}/avaliacao': 'Avaliou uma sugestão',
  'PUT /api/atendimento/numeros/{numero_id}/config': 'Alterou a configuração de um número',
  'POST /api/atendimento/numeros/{numero_id}/bloqueios': 'Bloqueou um contato',
  'DELETE /api/atendimento/numeros/{numero_id}/bloqueios/{jid}': 'Desbloqueou um contato',
  'DELETE /api/atendimento/contatos/{numero_id}/{jid}': 'Apagou os dados de um cliente',
};

export function acaoDaAuditoria(linha: Pick<LinhaAuditoria, 'metodo' | 'rota'>): string {
  const chave = `${linha.metodo} ${linha.rota}`;
  return Object.hasOwn(ACOES, chave) ? ACOES[chave] : chave;
}

const ALVOS: Record<string, string> = {
  id: 'nº',
  numero_id: 'número',
  conversa_id: 'conversa',
  pedido_id: 'sugestão',
  fato_id: 'fato',
};

export function alvoDaAuditoria(alvo: LinhaAuditoria['alvo']): string {
  if (!alvo || typeof alvo !== 'object') return '';
  return Object.entries(alvo)
    .map(([nome, valor]) => `${Object.hasOwn(ALVOS, nome) ? ALVOS[nome] : nome} ${valor}`)
    .join(', ');
}

export function resultadoDaAuditoria(status: number): string {
  if (status >= 200 && status < 300) return 'Feito';
  if (status === 403) return 'Recusado: sem permissão';
  if (status === 401) return 'Recusado: sessão encerrada';
  if (status === 404) return 'Não encontrado';
  if (status === 409 || status === 422) return 'Recusado pelo servidor';
  return `Falhou (HTTP ${status})`;
}
