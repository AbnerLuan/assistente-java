import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  FioAssistente,
  MensagemAssistente,
  RespostaAssistente,
  SituacaoAssistente,
} from '../core/api';
import { mensagemErro } from '../shared/erro';

// O mesmo MAX_PERGUNTA do backend (assistente_tecnica.py)
export const LIMITE_PERGUNTA_ASSISTENTE = 4000;

export const TEXTO_NAO_CONFIGURADA = 'A assistente técnica não está configurada neste servidor';
export const TEXTO_LIMITE_ASSISTENTE = 'Limite de perguntas atingido; tente de novo mais tarde';

// Por que a pergunta não foi respondida: o painel mostra cada caso de um jeito
export type ErroAssistente =
  | { tipo: 'nao_configurada'; mensagem: string }
  | { tipo: 'limite'; mensagem: string }
  | { tipo: 'erro'; mensagem: string };

function listaDe<T>(valor: unknown): T[] {
  return Array.isArray(valor) ? (valor as T[]) : [];
}

// Spec 42: a aba Pergunte à IA da Documentação. Provido pela tela: o estado vive enquanto ela está aberta.
@Injectable()
export class AssistenteService {
  private readonly http = inject(HttpClient);
  // As leituras param ao sair da tela; a pergunta (POST) não: a resposta fica gravada no servidor
  private readonly destroyRef = inject(DestroyRef);

  readonly situacao = signal<SituacaoAssistente | null>(null);
  readonly carregandoSituacao = signal(false);
  readonly erroSituacao = signal<string | null>(null);

  readonly fios = signal<FioAssistente[]>([]);
  readonly fioAtual = signal<string | null>(null);
  readonly mensagens = signal<MensagemAssistente[]>([]);
  readonly carregandoFio = signal(false);

  readonly perguntando = signal(false);
  readonly erro = signal<ErroAssistente | null>(null);

  carregar(): void {
    this.carregarSituacao();
    this.carregarFios();
  }

  carregarSituacao(): void {
    this.carregandoSituacao.set(true);
    this.erroSituacao.set(null);
    this.http
      .get<SituacaoAssistente>('/api/atendimento/assistente')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (s) => {
          if (s && typeof s === 'object' && !Array.isArray(s)) this.situacao.set(s);
          else this.erroSituacao.set('Resposta inesperada do servidor ao ler a assistente técnica.');
          this.carregandoSituacao.set(false);
        },
        error: (e: unknown) => {
          this.erroSituacao.set(mensagemErro(e, 'Não foi possível carregar a assistente técnica.'));
          this.carregandoSituacao.set(false);
        },
      });
  }

  carregarFios(): void {
    this.http
      .get<FioAssistente[]>('/api/atendimento/assistente/fios')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (fios) => this.fios.set(listaDe<FioAssistente>(fios)),
        // Os fios anteriores são um adicional: sem eles a pergunta continua funcionando
        error: () => this.fios.set([]),
      });
  }

  novaConversa(): void {
    if (this.perguntando()) return;
    this.fioAtual.set(null);
    this.mensagens.set([]);
    this.erro.set(null);
  }

  abrirFio(fioId: string): void {
    if (this.perguntando()) return;
    this.carregandoFio.set(true);
    this.erro.set(null);
    this.http
      .get<{ fio_id: string; mensagens: MensagemAssistente[] }>(
        `/api/atendimento/assistente/fios/${encodeURIComponent(fioId)}`,
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (r) => {
          this.fioAtual.set(fioId);
          this.mensagens.set(
            listaDe<MensagemAssistente>(r?.mensagens).map((m) => ({ ...m, fontes: listaDe(m.fontes) })),
          );
          this.carregandoFio.set(false);
        },
        error: (e: unknown) => {
          this.erro.set({ tipo: 'erro', mensagem: mensagemErro(e, 'Não foi possível abrir a conversa.') });
          this.carregandoFio.set(false);
        },
      });
  }

  // aoResponder roda só quando a resposta chegou (a tela limpa a caixa; com erro, a pergunta fica para tentar de novo)
  perguntar(pergunta: string, aoResponder?: () => void): void {
    const texto = pergunta.trim();
    if (!texto || this.perguntando()) return;
    this.perguntando.set(true);
    this.erro.set(null);
    // A pergunta aparece na hora; a resposta chega junto com o fio
    this.mensagens.update((lista) => [...lista, { papel: 'user', texto, fontes: [] }]);
    this.http
      .post<RespostaAssistente>('/api/atendimento/assistente/perguntar', {
        fio_id: this.fioAtual(),
        pergunta: texto,
      })
      .subscribe({
        next: (r) => {
          if (!r || typeof r !== 'object' || typeof r.resposta !== 'string') {
            this.falhar({ tipo: 'erro', mensagem: 'Resposta inesperada do servidor.' });
            return;
          }
          this.fioAtual.set(r.fio_id);
          this.mensagens.update((lista) => [
            ...lista,
            { papel: 'assistant', texto: r.resposta, fontes: listaDe(r.fontes) },
          ]);
          this.perguntando.set(false);
          aoResponder?.();
          this.carregarFios();
        },
        error: (e: unknown) => this.falhar(this.classificar(e)),
      });
  }

  private classificar(e: unknown): ErroAssistente {
    if (e instanceof HttpErrorResponse) {
      if (e.status === 409) return { tipo: 'nao_configurada', mensagem: TEXTO_NAO_CONFIGURADA };
      if (e.status === 429) return { tipo: 'limite', mensagem: TEXTO_LIMITE_ASSISTENTE };
    }
    return { tipo: 'erro', mensagem: mensagemErro(e, 'Não foi possível enviar a pergunta.') };
  }

  // A pergunta que não foi respondida sai da conversa (o servidor não a guardou, a não ser que a análise tenha falhado)
  private falhar(erro: ErroAssistente): void {
    this.mensagens.update((lista) => (lista.length && lista[lista.length - 1].papel === 'user' ? lista.slice(0, -1) : lista));
    this.erro.set(erro);
    this.perguntando.set(false);
  }
}
