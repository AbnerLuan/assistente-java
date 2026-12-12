import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

// Spec A (cobrança): rotas da equipe. Nada daqui guarda a resposta; a equipe lê, age com motivo e relê.
export interface CondicaoDaCobranca {
  id: number;
  tipo: string;
  valor: number | null;
  inicio: string;
  fim: string | null;
  motivo: string;
  criado_por: string | null;
  encerrada_em: string | null;
  motivo_do_encerramento: string | null;
}

export interface PagamentoDaCobranca {
  id: number;
  vencimento: string;
  valor_centavos: number;
  forma: string;
  estado: string;
  pago_em: string | null;
  link_fatura: string | null;
  baixa_manual_motivo: string | null;
}

export interface EventoDaAssinatura {
  id: number;
  acao: string;
  de: string;
  para: string;
  origem: string;
  motivo: string | null;
  em: string;
  membro: string | null;
}

export interface AssinaturaDaCobranca {
  id: number;
  estado: string;
  estado_calculado: string;
  // Spec X, lote 6 (X20): a equipe marcou a conta como teste; o teste não vence
  conta_de_teste?: boolean;
  plano: string;
  plano_nome: string;
  periodicidade: string;
  teste_ate: string | null;
  suspensa_por: string | null;
  cancelar_em: string | null;
  dias_de_atraso: number;
  cortesia: boolean;
  ligada_no_asaas: boolean;
  forma: string | null;
  cartao_confirmado: boolean;
  valor_hoje_centavos: number | null;
  proximo_vencimento: string;
  valor_proximo_vencimento_centavos: number | null;
}

export interface FichaDaCobranca {
  assinatura: AssinaturaDaCobranca | null;
  condicoes: CondicaoDaCobranca[];
  pagamentos: PagamentoDaCobranca[];
  eventos: EventoDaAssinatura[];
  cortesias_no_mes: number;
}

export interface PrecoDoPlano {
  id: number;
  periodicidade: string;
  valor_centavos: number;
  vigente_desde: string;
  aplicacao: string;
  dias_para_existentes: number | null;
  existentes_a_partir_de: string | null;
  motivo: string;
  criado_por: string | null;
}

export interface PlanoDaEquipe {
  codigo: string;
  nome: string;
  ativo: boolean;
  precos: PrecoDoPlano[];
  vigentes: { mensal: number | null; anual: number | null };
  // Spec O, O7: o preço combinado de cada número de WhatsApp adicional (só cadastro; a cobrança automática vem depois)
  preco_numero_adicional_centavos?: number | null;
  // Spec X, lote 4, X16: o anual parcelado no cartão (só cadastro; o total é parcelas x parcela). Ausente em backend anterior.
  anual_no_cartao?: { parcelas: number; parcela_centavos: number; total_centavos: number } | null;
}

export interface LinhaDaPrevia {
  cliente_id: number;
  assinatura_id: number;
  de: string;
  para: string;
  dias_de_atraso: number;
}

@Injectable({ providedIn: 'root' })
export class CobrancaDaEquipeService {
  private readonly http = inject(HttpClient);

  ficha(clienteId: number): Observable<FichaDaCobranca> {
    return this.http.get<FichaDaCobranca>(`/api/equipe/clientes/${clienteId}/cobranca`);
  }

  criarAssinatura(clienteId: number, plano: string, periodicidade: string, testeAte: string): Observable<unknown> {
    return this.http.post(`/api/equipe/clientes/${clienteId}/assinatura`, { plano, periodicidade, teste_ate: testeAte });
  }

  criarCondicao(clienteId: number, corpo: Record<string, unknown>): Observable<unknown> {
    return this.http.post(`/api/equipe/clientes/${clienteId}/assinatura/condicoes`, corpo);
  }

  encerrarCondicao(clienteId: number, condicaoId: number, motivo: string): Observable<unknown> {
    return this.http.post(`/api/equipe/clientes/${clienteId}/assinatura/condicoes/${condicaoId}/encerrar`, { motivo });
  }

  baixaManual(clienteId: number, valorCentavos: number, vencimento: string, pagoEm: string, motivo: string): Observable<unknown> {
    return this.http.post(`/api/equipe/clientes/${clienteId}/pagamentos/manual`, {
      valor_centavos: valorCentavos,
      vencimento,
      pago_em: pagoEm,
      motivo,
    });
  }

  acao(clienteId: number, acao: 'suspender' | 'reativar', motivo: string): Observable<unknown> {
    return this.http.post(`/api/equipe/clientes/${clienteId}/assinatura/${acao}`, { motivo });
  }

  cancelar(clienteId: number, motivo: string, quando: 'agora' | 'fim_do_periodo'): Observable<unknown> {
    return this.http.post(`/api/equipe/clientes/${clienteId}/assinatura/cancelar`, { motivo, quando });
  }

  ligarNoAsaas(clienteId: number, forma: 'cartao' | 'boleto'): Observable<unknown> {
    return this.http.post(`/api/equipe/clientes/${clienteId}/assinatura/asaas`, { forma });
  }

  sincronizar(clienteId: number): Observable<unknown> {
    return this.http.post(`/api/equipe/clientes/${clienteId}/assinatura/asaas/sincronizar`, {});
  }

  planos(): Observable<PlanoDaEquipe[]> {
    return this.http.get<PlanoDaEquipe[]>('/api/equipe/planos');
  }

  ligarPlano(codigo: string, ativo: boolean, motivo: string): Observable<unknown> {
    return this.http.patch(`/api/equipe/planos/${codigo}`, { ativo, motivo });
  }

  precoDoNumeroAdicional(codigo: string, centavos: number | null, motivo: string): Observable<unknown> {
    return this.http.patch(`/api/equipe/planos/${codigo}`, { preco_numero_adicional_centavos: centavos, motivo });
  }

  // Spec X, lote 4, X16: o anual no cartão (parcelas x parcela); nulo apaga. Só cadastro: nada é cobrado parcelado
  anualNoCartao(codigo: string, valor: { parcelas: number; parcela_centavos: number } | null, motivo: string): Observable<unknown> {
    return this.http.patch(`/api/equipe/planos/${codigo}`, { anual_no_cartao: valor, motivo });
  }

  novoPreco(codigo: string, corpo: Record<string, unknown>): Observable<unknown> {
    return this.http.post(`/api/equipe/planos/${codigo}/precos`, corpo);
  }

  assinaturasDoPlano(codigo: string): Observable<{ cliente_id: number; assinatura_id: number }[]> {
    return this.http.get<{ cliente_id: number; assinatura_id: number }[]>(`/api/equipe/planos/${codigo}/assinaturas`);
  }

  previa(): Observable<LinhaDaPrevia[]> {
    return this.http.get<LinhaDaPrevia[]>('/api/equipe/cobranca/previa');
  }
}

export function reais(centavos: number | null | undefined): string {
  return centavos === null || centavos === undefined ? '—' : (centavos / 100).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
}

export function dia(iso: string | null | undefined): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso ?? '');
  return m ? `${m[3]}/${m[2]}/${m[1]}` : '—';
}
