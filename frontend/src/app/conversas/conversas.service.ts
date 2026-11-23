import { Injectable, inject, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Observable, map, tap, throwError } from 'rxjs';
import {
  Conversa,
  ConversaAlteracao,
  ConversaNova,
  Eu,
  Fato,
  PaginaMensagens,
  Perfil,
  PerfilInstalacao,
  Resumo,
  Status,
} from '../core/api';
import { perfilDoStatus } from '../core/status.service';
import { mensagemErro } from '../shared/erro';
import { nomeDoChat } from '../shared/telefone';

export type FiltroConversas = 'todas' | 'autorizadas' | 'pendentes';

// Spec 29: o perfil pelo /api/eu, que chega antes da tela (app.config e permissaoGuard), ou pelo
// /api/status no administrador recém-logado (o eu dele nasce sem perfil). null enquanto nenhum dos
// dois disse: quem decide por ele não mostra nem carrega o que só vale no PESSOAL.
export function perfilDaTela(eu: Eu | null, status: Status | null): PerfilInstalacao | null {
  const doEu = eu?.perfil;
  return doEu === 'PESSOAL' || doEu === 'ATENDIMENTO' ? doEu : perfilDoStatus(status);
}

const BASE = '/api/conversas';

// A janela da memória do assistente: passando do máximo de mensagens, as mais antigas viram resumo
// e ficam as mais recentes. Cópia de constantes do backend, citada só pela ajuda.
export const JANELA_MEMORIA = {
  // db.py, JANELA_MAX (60)
  maximo: 60,
  // db.py, JANELA_MIN (30)
  minimo: 30,
};

// Pelo id da conversa: o jid sozinho não identifica (o mesmo jid pode existir em dois números).
function url(id: number, sufixo = ''): string {
  return `${BASE}/${id}${sufixo}`;
}

function idValido(id: number): boolean {
  return Number.isSafeInteger(id) && id > 0;
}

// Transform do parâmetro :id da rota: só inteiro positivo. O resto (a URL antiga com o jid,
// "1.5", "-3") vira NaN, e o serviço não faz requisição com ele.
export function idDaRota(valor: unknown): number {
  const texto = typeof valor === 'number' ? String(valor) : typeof valor === 'string' ? valor.trim() : '';
  const id = /^\d+$/.test(texto) ? Number(texto) : NaN;
  return idValido(id) ? id : NaN;
}

// Spec 24b: o PUT de autorizar uma conversa sem destino volta 409 com um detail técnico (rota da API);
// a tela mostra este texto no lugar dele.
export const AUTORIZAR_SEM_DESTINO = 'Defina o destino da conversa antes de autorizar.';

export function erroAoAutorizar(erro: unknown): unknown {
  return erro instanceof HttpErrorResponse && erro.status === 409
    ? new Error(AUTORIZAR_SEM_DESTINO)
    : erro;
}

@Injectable({ providedIn: 'root' })
export class ConversasService {
  private readonly http = inject(HttpClient);

  readonly lista = signal<Conversa[]>([]);
  readonly filtro = signal<FiltroConversas>('todas');
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);

  // Conversas abertas por obter() ou alteradas, para rotulo() mesmo sem a lista carregada.
  private readonly vistas = new Map<number, Conversa>();
  // Excluídas com sucesso: só para rotulo() citar a própria num aviso atrasado; não contam como
  // gêmeas em nomear(), senão a outra conversa do mesmo jid ficaria ambígua para sempre.
  private readonly excluidas = new Map<number, Conversa>();

  carregar(filtro: FiltroConversas = this.filtro()): void {
    this.filtro.set(filtro);
    this.carregando.set(true);
    this.erro.set(null);
    let params = new HttpParams();
    if (filtro !== 'todas') params = params.set('autorizada', String(filtro === 'autorizadas'));
    this.http.get<Conversa[]>(BASE, { params }).subscribe({
      next: (conversas) => {
        // Resposta de um filtro antigo que chegou atrasada não pode sobrescrever a atual.
        if (filtro !== this.filtro()) return;
        this.lista.set(conversas);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        if (filtro !== this.filtro()) return;
        this.erro.set(mensagemErro(e, 'Não foi possível carregar as conversas.'));
        this.carregando.set(false);
      },
    });
  }

  obter(id: number): Observable<Conversa> {
    return this.em(id, '', (u) => this.http.get<Conversa>(u)).pipe(
      tap((c) => {
        if (c) {
          this.excluidas.delete(c.id);
          this.vistas.set(c.id, c);
        }
      }),
    );
  }

  // 201 cria; 200 significa que o jid já estava cadastrado nesse número e foi atualizado.
  criar(dados: ConversaNova): Observable<{ conversa: Conversa; nova: boolean }> {
    return this.http.post<Conversa>(BASE, dados, { observe: 'response' }).pipe(
      map((r) => ({ conversa: r.body as Conversa, nova: r.status === 201 })),
      tap(({ conversa }) => this.substituir(conversa)),
    );
  }

  alterar(id: number, dados: ConversaAlteracao): Observable<Conversa> {
    return this.em(id, '', (u) => this.http.put<Conversa>(u, dados)).pipe(tap((c) => this.substituir(c)));
  }

  trocarDestino(id: number, tipo: string, destinoId: number): Observable<Conversa> {
    return this.em(id, '/destino', (u) => this.http.put<Conversa>(u, { tipo, id: destinoId })).pipe(
      tap((c) => this.substituir(c)),
    );
  }

  excluir(id: number): Observable<void> {
    return this.em(id, '', (u) => this.http.delete<void>(u)).pipe(
      tap(() => {
        const c = this.lista().find((x) => x.id === id) ?? this.vistas.get(id);
        if (c) this.excluidas.set(id, c);
        this.vistas.delete(id);
        this.lista.update((l) => l.filter((x) => x.id !== id));
      }),
    );
  }

  limparHistorico(id: number): Observable<Conversa> {
    return this.em(id, '/limpar', (u) => this.http.post<Conversa>(u, {})).pipe(
      tap((c) => this.substituir(c)),
    );
  }

  mensagens(id: number, antesDe: number | null, limite = 50): Observable<PaginaMensagens> {
    let params = new HttpParams().set('limite', limite);
    if (antesDe !== null) params = params.set('antes_de', antesDe);
    return this.em(id, '/mensagens', (u) => this.http.get<PaginaMensagens>(u, { params }));
  }

  fatos(id: number): Observable<Fato[]> {
    return this.em(id, '/fatos', (u) => this.http.get<Fato[]>(u));
  }

  adicionarFato(id: number, texto: string): Observable<Fato> {
    return this.em(id, '/fatos', (u) => this.http.post<Fato>(u, { texto }));
  }

  removerFato(id: number, fatoId: number): Observable<void> {
    return this.em(id, `/fatos/${fatoId}`, (u) => this.http.delete<void>(u));
  }

  perfil(id: number): Observable<Perfil> {
    return this.em(id, '/perfil', (u) => this.http.get<Perfil>(u));
  }

  salvarPerfil(id: number, conteudo_md: string): Observable<Perfil> {
    return this.em(id, '/perfil', (u) => this.http.put<Perfil>(u, { conteudo_md }));
  }

  resumo(id: number): Observable<Resumo> {
    return this.em(id, '/resumo', (u) => this.http.get<Resumo>(u));
  }

  salvarResumo(id: number, resumo: string): Observable<Resumo> {
    return this.em(id, '/resumo', (u) => this.http.put<Resumo>(u, { resumo }));
  }

  apagarResumo(id: number): Observable<void> {
    return this.em(id, '/resumo', (u) => this.http.delete<void>(u));
  }

  // Como citar a conversa num aviso que chega depois de o usuário ter ido para outra: pelo jid,
  // como as abas da memória sempre citaram (o id é interno e não diz nada a quem lê).
  rotulo(id: number): string {
    const c = this.lista().find((x) => x.id === id) ?? this.vistas.get(id) ?? this.excluidas.get(id);
    return c ? this.nomear(c, nomeDoChat(c.jid, c.apelido)) : `Conversa ${id}`;
  }

  // O nome sozinho é ambíguo quando o mesmo jid está cadastrado em outro número: aí vai o número junto.
  nomear(c: Conversa, nome: string = c.jid): string {
    const conhecidas = [...this.lista(), ...this.vistas.values()];
    const ambigua = conhecidas.some((x) => x.id !== c.id && x.jid === c.jid);
    return ambigua ? `${nome} (${c.numero_apelido || `#${c.numero_id}`})` : nome;
  }

  // Id que não é inteiro positivo (URL antiga com o jid) não vira requisição: falha como o 404.
  private em<T>(id: number, sufixo: string, fazer: (u: string) => Observable<T>): Observable<T> {
    if (!idValido(id)) {
      return throwError(
        () => new HttpErrorResponse({ status: 404, error: { detail: 'Conversa não encontrada.' } }),
      );
    }
    return fazer(url(id, sufixo));
  }

  // Mantém a lista coerente com o filtro atual após uma alteração feita em outra tela.
  private substituir(conversa: Conversa): void {
    this.excluidas.delete(conversa.id);
    this.vistas.set(conversa.id, conversa);
    const filtro = this.filtro();
    const entra = filtro === 'todas' || conversa.autorizada === (filtro === 'autorizadas');
    this.lista.update((l) => {
      const semEla = l.filter((c) => c.id !== conversa.id);
      if (!entra) return semEla;
      const i = l.findIndex((c) => c.id === conversa.id);
      if (i < 0) return [conversa, ...l];
      const copia = [...l];
      copia[i] = conversa;
      return copia;
    });
  }
}
