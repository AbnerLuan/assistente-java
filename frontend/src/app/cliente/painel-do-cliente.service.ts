import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, catchError, map, of, shareReplay, tap } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { ConexaoDoNumero, EtapaDaAtivacao, MotivoIa } from '../core/api';

// Spec P, D3: o modo do painel é do servidor (GET /api/cliente/painel); o front só obedece.
export type ModoDoPainel = 'cliente' | 'operacao';

// Os itens do menu que o servidor diz que existem para esta pessoa (D4, D10).
export type ItemDoMenuDoCliente =
  | 'inicio'
  | 'indicadores'
  | 'conversas'
  | 'esperando'
  | 'agenda'
  | 'configurar'
  | 'agenda-configurar'
  | 'whatsapp'
  | 'relatorios'
  | 'envio-em-massa'
  | 'equipe'
  | 'plano'
  | 'ajuda'
  | 'conta';

export interface PassoDoInicio {
  passo: 'termo' | 'conectar' | 'base' | 'instrucoes' | 'ia' | 'teste';
  // null: o servidor não sabe conferir o passo: a tela mostra como link. Os quatro são conferidos nos fatos (D14).
  feito: boolean | null;
}

// U5 lote 2 (U4): "a IA responde neste número agora?", da regra única do servidor (a mesma do resumo do número).
export interface IaDoNumero {
  numero_id: number;
  apelido: string | null;
  principal: boolean;
  conexao: ConexaoDoNumero;
  // A base deste número tem "Serviços e preços" (o aviso de Configurar a IA é por número, não do cliente inteiro).
  com_servicos: boolean;
  responde: boolean;
  motivo: MotivoIa;
  frase: string;
}

export interface PainelDoCliente {
  modo: ModoDoPainel;
  cliente: { nome: string; nome_exibicao: string | null; tem_logo: boolean } | null;
  responsavel: boolean;
  // Só na sessão de acesso da equipe a este cliente (D18).
  ver_como: { modo: 'ver' | 'editar' } | null;
  menu: string[];
  primeiros_passos: PassoDoInicio[] | null;
  // O "fale com a gente": o link do WhatsApp da empresa, vindo da configuração. Só link, nunca envia.
  suporte: { whatsapp: string; link: string } | null;
  // Spec O, O7: quantos números de WhatsApp o cliente pode ter (a equipe ajusta em Acessos do cliente; o padrão é 1). Ausente na operação.
  numeros_limite?: number | null;
  // Só no modo cliente; ausente em servidor anterior (a tela não decide nada sem ele).
  ia_por_numero?: IaDoNumero[];
  // Spec X, lote 2: as seis etapas da ativação enquanto a IA não responde; ausente depois (o Início volta ao normal) ou em servidor anterior.
  ativacao?: EtapaDaAtivacao[];
}

export const PAINEL_DE_OPERACAO: PainelDoCliente = {
  modo: 'operacao',
  cliente: null,
  responsavel: false,
  ver_como: null,
  menu: [],
  primeiros_passos: null,
  suporte: null,
};

const URL = '/api/cliente/painel';

function valido(corpo: unknown): corpo is PainelDoCliente {
  const modo = (corpo as { modo?: unknown } | null)?.modo;
  return !!corpo && typeof corpo === 'object' && (modo === 'cliente' || modo === 'operacao');
}

// Spec P, D3 e D10. Quem decide se a pessoa vê o painel do cliente ou o de hoje. No PESSOAL a rota dá 404, e erro de
// rede ou resposta estranha também valem "operacao": a tela de sempre, e a barreira de verdade fica no servidor.
@Injectable({ providedIn: 'root' })
export class PainelDoClienteService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);

  readonly painel = signal<PainelDoCliente | null>(null);
  readonly modo = computed<ModoDoPainel>(() => this.painel()?.modo ?? 'operacao');
  // D18: a equipe que olha o painel do cliente pode abrir as telas dela no mesmo cliente.
  readonly telasDaEquipe = signal(false);
  // U5 lote 2 (U4): a resposta da IA por número, para o selo da conversa e da lista
  readonly iaPorNumero = computed(() => this.painel()?.ia_por_numero ?? []);

  // A conta ainda está sendo ativada pela equipe: o Início mostra o andamento e as telas que dependem do WhatsApp mostram um estado vazio só
  readonly ativacao = computed(() => this.painel()?.ativacao ?? null);
  // Um sinal só para "antes de conectar" (a etapa 4 da ativação): só vale com a lista presente; sem ela a conta já responde e cada tela segue o seu aviso de sempre
  readonly antesDeConectar = computed(() => {
    const etapas = this.ativacao();
    return !!etapas && etapas.find((e) => e.etapa === 'whatsapp_conectado')?.estado !== 'feito';
  });

  private pedido: Observable<PainelDoCliente> | null = null;
  private doToken: string | null = null;

  // O resultado vale para a sessão (o token) que o pediu: outro login ou a renovação relê, e a chave ligada no meio da sessão
  // aparece no próximo pedido.
  carregar(forcar = false): Observable<PainelDoCliente> {
    const token = this.auth.token();
    const atual = this.painel();
    if (!forcar && atual && this.doToken === token) return of(atual);
    if (this.pedido && this.doToken === token) return this.pedido;
    this.doToken = token;
    const pedido = this.http.get<unknown>(URL).pipe(
      map((corpo) => (valido(corpo) ? corpo : PAINEL_DE_OPERACAO)),
      // Relendo com o painel já na tela, uma falha de rede ou do servidor não derruba o modo (só o 404 e a resposta estranha valem "operacao")
      // Na releitura forçada, qualquer erro (403, 404, 429, 5xx, rede) mantém o painel atual; só a primeira carga cai em "operacao"
      catchError(() => of(forcar && atual ? atual : PAINEL_DE_OPERACAO)),
      tap((painel) => {
        this.painel.set(painel);
        this.pedido = null;
      }),
      shareReplay(1),
    );
    this.pedido = pedido;
    return pedido;
  }

  // Spec P, P2 (D14): "revisei" (as instruções da IA) ou "dispensar" (só o responsável). Relê o painel: os passos mudam no servidor.
  registrarPasso(acao: 'revisei' | 'dispensar'): Observable<void> {
    return this.http
      .post<void>('/api/cliente/primeiros-passos', { acao })
      .pipe(tap(() => this.carregar(true).subscribe()));
  }

  limpar(): void {
    this.painel.set(null);
    this.pedido = null;
    this.doToken = null;
    this.telasDaEquipe.set(false);
  }

  iaDoNumero(numeroId: number | null | undefined): IaDoNumero | null {
    return this.iaPorNumero().find((n) => n.numero_id === numeroId) ?? null;
  }

  temNoMenu(item: ItemDoMenuDoCliente): boolean {
    return this.painel()?.menu.includes(item) ?? false;
  }
}
