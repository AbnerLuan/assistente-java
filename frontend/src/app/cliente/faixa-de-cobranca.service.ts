import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { catchError, of } from 'rxjs';
import { mensagemDaCobranca } from '../shared/mensagens-da-cobranca';
// Spec P, D11 e CAP.8; spec A (cobrança), D19: GET /api/conta/cobranca dá {estado, teste_ate, dias_de_atraso, suspensao_em, link_pagamento?...}.
// Sem a rota (404), com erro ou com {"estado": null}: nenhuma faixa e nenhum erro na tela.
export interface Cobranca {
  estado: string | null;
  teste_ate?: string | null;
  dias_de_atraso?: number | null;
  suspensao_em?: string | null;
  link_pagamento?: string | null;
  // Só o responsável recebe o que segue (spec A, D19)
  // Spec X, lote 2 (DXL2.6): a assinatura está ligada no Asaas (sem isso o vencimento é só um cálculo); ausente em servidor anterior
  cobranca_ativa?: boolean;
  plano?: string | null;
  // Spec AS: a periodicidade ('mensal', 'anual' ou 'anual_parcelado'), o parcelamento do anual no cartão (12x de R$ 237,00), o cartão já cadastrado e o botão "Cadastrar cartão"
  periodicidade?: string;
  parcelas?: number | null;
  parcela_centavos?: number | null;
  cartao_confirmado?: boolean;
  pode_cadastrar_cartao?: boolean;
  valor_centavos?: number | null;
  proximo_vencimento?: string | null;
  reajuste_em?: string | null;
  reajuste_valor_centavos?: number | null;
  condicao_ate?: string | null;
  historico?: ItemDoHistorico[];
}

export interface ItemDoHistorico {
  vencimento: string;
  valor_centavos: number;
  forma: string;
  estado: string;
  pago_em: string | null;
  link_fatura: string | null;
}

export interface FaixaDaCobranca {
  tom: 'alerta' | 'erro' | 'info';
  texto: string;
  // "Pagar": o link da fatura em aberto, quando a pessoa o recebe (o responsável).
  pagar: string | null;
}

function dia(iso: string | null | undefined): string | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso ?? '');
  return m ? `${m[3]}/${m[2]}` : null;
}

// A faixa do teste só aparece nos 3 últimos dias (spec A, D3).
function faltamAte3Dias(iso: string | null | undefined, agora: Date): boolean {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso ?? '');
  if (!m) return false;
  const fim = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), 23, 59, 59).getTime();
  const dias = (fim - agora.getTime()) / 86_400_000;
  return dias >= 0 && dias <= 3;
}

export function faixaDaCobranca(c: Cobranca | null, agora = new Date()): FaixaDaCobranca | null {
  if (!c || typeof c.estado !== 'string') return null;
  const pagar =
    typeof c.link_pagamento === 'string' && c.link_pagamento.startsWith('https://')
      ? c.link_pagamento
      : null;
  switch (c.estado) {
    case 'atrasada': {
      const quando = dia(c.suspensao_em);
      return {
        tom: 'alerta',
        texto: `Pagamento em atraso${quando ? `: a IA pausa em ${quando}` : ''}.`,
        pagar,
      };
    }
    case 'suspensa':
      return {
        tom: 'erro',
        texto: 'IA pausada; as mensagens continuam guardadas. Pague para reativar.',
        pagar,
      };
    case 'cancelada':
      return { tom: 'erro', texto: 'Assinatura cancelada. Fale com a gente.', pagar: null };
    case 'teste': {
      const ate = dia(c.teste_ate);
      return ate && faltamAte3Dias(c.teste_ate, agora)
        ? { tom: 'info', texto: `Seu teste vai até ${ate}.`, pagar: null }
        : null;
    }
    default:
      return null;
  }
}

@Injectable({ providedIn: 'root' })
export class FaixaDaCobrancaService {
  private readonly http = inject(HttpClient);
  private readonly cobranca = signal<Cobranca | null>(null);

  readonly faixa = computed(() => faixaDaCobranca(this.cobranca()));
  // A cobrança inteira, para a "Minha assinatura" do responsável (vazia sem assinatura).
  readonly dados = computed(() => {
    const c = this.cobranca();
    return c && typeof c.estado === 'string' ? c : null;
  });

  // Spec U5, lote 7 (U21a): a cobrança está ligada e a conta ainda não tem assinatura ({"estado": null}); com a rota ausente ou com erro, não é isto
  readonly semAssinatura = computed(() => {
    const c = this.cobranca();
    return c !== null && c.estado === null;
  });

  carregar(): void {
    this.http
      .get<Cobranca>('/api/conta/cobranca')
      .pipe(catchError(() => of(null)))
      .subscribe((c) => this.cobranca.set(c && typeof c === 'object' ? c : null));
  }

  // Spec AS (DAS.3): o responsável pede o link do cartão (checkout recorrente do Asaas: o cartão fica guardado e nada é cobrado no ato)
  readonly linkDoCartao = signal<string | null>(null);
  readonly gerandoCartao = signal(false);
  // Falso quando o navegador bloqueou a nova aba: a tela mostra o link para a pessoa clicar, em vez de dizer que abriu
  readonly cartaoAbriu = signal(false);
  readonly erroDoCartao = signal<string | null>(null);

  cadastrarCartao(): void {
    if (this.gerandoCartao()) return;
    this.gerandoCartao.set(true);
    this.erroDoCartao.set(null);
    this.http.post<{ link: string; expira_em: string }>('/api/conta/cobranca/cartao', null).subscribe({
      next: (r) => {
        this.gerandoCartao.set(false);
        if (typeof r?.link === 'string' && r.link.startsWith('https://')) {
          this.linkDoCartao.set(r.link);
          // Sem "noopener" no 3º argumento o navegador devolve a janela (com ele devolve sempre null): null aqui é bloqueio. O opener sai logo em seguida.
          const aba = window.open(r.link, '_blank');
          if (aba) aba.opener = null;
          this.cartaoAbriu.set(aba !== null);
        } else {
          this.erroDoCartao.set('Não foi possível abrir a página do cartão agora. Tente de novo em instantes.');
        }
      },
      error: (e) => {
        this.gerandoCartao.set(false);
        this.erroDoCartao.set(mensagemDaCobranca(e, 'cliente'));
      },
    });
  }

  limpar(): void {
    this.cobranca.set(null);
  }
}
