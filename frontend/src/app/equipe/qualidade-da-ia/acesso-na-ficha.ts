import { HttpClient, HttpContext } from '@angular/common/http';
import { DOCUMENT, Injectable, OnDestroy, inject, signal } from '@angular/core';
import { AcessoAberto, ModoDoAcesso } from '../../core/api';
import { TOKEN_DO_CONTEXTO } from '../../core/token-do-contexto';
import { mensagemErro } from '../../shared/erro';
import { EquipeService } from '../equipe.service';

// Spec O, O2 (D7) e spec U5 lote 3, U7: a ficha de um cliente opera o cliente pela sessão de acesso da F4 (auditada). O acesso é UM POR VISITA à ficha, não um por aba: o componente pai da ficha
// (FichaDoClienteRaiz) provê esta classe, a primeira aba que precisa abre o acesso `ver` e as outras o reaproveitam enquanto vale; "Passar a editar" pede o motivo e usa a rota do próprio
// acesso (que encerra o `ver` e abre um `editar`), e o `editar` vale pelo resto da visita (até vencer ou encerrar). O acesso se encerra quando o pai da ficha é destruído (saiu da ficha) e, se
// a página fecha ou recarrega, no `pagehide` (fetch com keepalive e o Authorization: o sendBeacon não leva cabeçalho). O token fica só neste campo privado: nunca vai para um signal, para o
// AuthService, para o armazenamento do navegador nem para a rota. Quem usa o acesso pede o contexto HTTP aqui (`httpContext`), e sem acesso aberto a chamada falha em vez de cair no token da equipe.
@Injectable()
export class AcessoNaFicha implements OnDestroy {
  private readonly equipe = inject(EquipeService);
  private readonly http = inject(HttpClient);
  private readonly janela = inject(DOCUMENT).defaultView;

  private token: string | null = null;

  readonly modo = signal<ModoDoAcesso | null>(null);
  readonly erro = signal<string | null>(null);
  readonly passando = signal(false);
  readonly erroAoEditar = signal<string | null>(null);
  readonly clienteId = signal<number | null>(null);
  // O acesso passou do prazo (60 minutos, sem renovação): a aba pede para ser reaberta
  readonly encerrado = signal(false);

  private destruido = false;
  private vence: ReturnType<typeof setTimeout> | null = null;
  // Um pedido de abertura em voo (para duas abas seguidas não abrirem dois acessos)
  private abrindo = false;

  constructor() {
    // Fechou ou recarregou a página: o acesso se encerra (a auditoria registra o encerramento). Voltando pelo histórico (cache de páginas) o acesso já não vale
    this.janela?.addEventListener('pagehide', this.aoSairDaPagina);
    this.janela?.addEventListener('pageshow', this.aoVoltarParaAPagina);
  }

  // Abre o acesso ao cliente, ou reaproveita o que já vale (da mesma visita). Outro cliente na mesma visita encerra o anterior; um acesso vencido abre outro.
  abrir(clienteId: number): void {
    if (this.destruido) return;
    this.erro.set(null);
    if (this.clienteId() === clienteId && (this.abrindo || (this.token && !this.encerrado()))) return;
    if (this.token) this.largarOAcesso();
    this.clienteId.set(clienteId);
    this.encerrado.set(false);
    this.abrindo = true;
    this.equipe.abrirAcessoParaVer(clienteId).subscribe({
      next: (a) => {
        this.abrindo = false;
        if (this.destruido || this.clienteId() !== clienteId) this.encerrarAcesso(a.token);
        else this.guardar(a);
      },
      error: (e: unknown) => {
        this.abrindo = false;
        this.erro.set(mensagemErro(e, 'Não foi possível abrir o acesso a este cliente.'));
      },
    });
  }

  // Fail-closed: sem acesso aberto nenhum pedido sai com o token da equipe (que operaria a instalação, não este cliente)
  httpContext(): HttpContext {
    if (!this.token) throw new Error('Acesso ao cliente ainda não aberto.');
    return new HttpContext().set(TOKEN_DO_CONTEXTO, this.token);
  }

  passarParaEditar(motivo: string, depois?: () => void): void {
    if (this.passando() || !this.token) return;
    this.passando.set(true);
    this.erroAoEditar.set(null);
    this.http.post<AcessoAberto>('/api/equipe/acesso-atual/editar', { motivo }, { context: this.httpContext() }).subscribe({
      next: (a) => {
        // Saiu da aba com o pedido em voo: o acesso de editar recém-aberto não pode ficar órfão
        if (this.destruido) return this.encerrarAcesso(a.token);
        this.passando.set(false);
        this.guardar(a);
        depois?.();
      },
      error: (e: unknown) => {
        this.passando.set(false);
        this.erroAoEditar.set(mensagemErro(e, 'Não foi possível passar a editar.'));
      },
    });
  }

  private guardar(a: AcessoAberto): void {
    this.token = a.token;
    this.modo.set(a.modo);
    this.agendarVencimento(a.expira_em);
  }

  private agendarVencimento(expiraEm: string): void {
    if (this.vence) clearTimeout(this.vence);
    const ms = Date.parse(expiraEm) - Date.now();
    if (!Number.isFinite(ms)) return;
    this.vence = setTimeout(
      () => {
        this.token = null;
        this.modo.set(null);
        this.encerrado.set(true);
      },
      Math.max(ms, 0),
    );
  }

  // Encerra um acesso pelo token dele (a resposta chegou depois de a aba sair); se falhar, ele vence sozinho
  private encerrarAcesso(token: string): void {
    const contexto = new HttpContext().set(TOKEN_DO_CONTEXTO, token);
    this.http.delete<void>('/api/equipe/acesso-atual', { context: contexto }).subscribe({ error: () => undefined });
  }

  // Saiu da ficha (o pai foi destruído): encerra o acesso (fica registrado na auditoria do cliente); se falhar, ele vence sozinho
  ngOnDestroy(): void {
    this.destruido = true;
    this.janela?.removeEventListener('pagehide', this.aoSairDaPagina);
    this.janela?.removeEventListener('pageshow', this.aoVoltarParaAPagina);
    this.largarOAcesso();
  }

  private largarOAcesso(): void {
    if (this.vence) clearTimeout(this.vence);
    this.vence = null;
    const token = this.token;
    this.token = null;
    this.modo.set(null);
    if (token) this.encerrarAcesso(token);
  }

  // A página vai embora (fechar a aba, recarregar, outro endereço): o pedido sobrevive à página com keepalive. O Angular não roda mais aqui, então vai pelo fetch direto, com o token do acesso
  private readonly aoSairDaPagina = (): void => {
    const token = this.token;
    if (!token) return;
    this.token = null;
    this.modo.set(null);
    if (this.vence) clearTimeout(this.vence);
    this.vence = null;
    try {
      void fetch('/api/equipe/acesso-atual', { method: 'DELETE', keepalive: true, headers: { Authorization: `Bearer ${token}` } }).catch(() => undefined);
    } catch {
      // Sem fetch: o acesso vence sozinho
    }
  };

  // Voltou do cache de páginas depois de o acesso ter sido encerrado no pagehide: a aba pede para ser reaberta
  private readonly aoVoltarParaAPagina = (e: Event): void => {
    if ((e as PageTransitionEvent).persisted && !this.token && this.clienteId() !== null) {
      this.encerrado.set(true);
    }
  };
}
