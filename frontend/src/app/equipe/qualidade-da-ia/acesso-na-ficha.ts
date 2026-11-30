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
  // Quando o acesso vence (ms); conferido na hora de reaproveitar, porque o setTimeout atrasa com o computador dormindo
  private expiraEm = Number.NaN;
  // O pedido de abertura em voo: o número do pedido (cada abertura ganha um) e o cliente dele. Só a resposta do pedido atual vale; a de um pedido velho é encerrada na hora
  private pedido = 0;
  private abrindoCliente: number | null = null;

  constructor() {
    // Fechou ou recarregou a página: o acesso se encerra (a auditoria registra o encerramento). Voltando pelo histórico (cache de páginas) o acesso já não vale
    this.janela?.addEventListener('pagehide', this.aoSairDaPagina);
    this.janela?.addEventListener('pageshow', this.aoVoltarParaAPagina);
  }

  // Abre o acesso de leitura ao cliente, ou reaproveita o de leitura que ainda vale (da mesma visita, conferindo o expira_em agora). Outro cliente, acesso vencido ou um acesso de EDITAR
  // (o editar pedido numa aba não vale para as outras: ele se encerra e abre-se um de leitura) abrem outro, encerrando o anterior.
  abrir(clienteId: number): void {
    if (this.destruido) return;
    this.erro.set(null);
    const mesmoCliente = this.clienteId() === clienteId;
    if (mesmoCliente && this.abrindoCliente === clienteId) return;
    // Com um "Passar a editar" em voo o de leitura já está sendo encerrado pelo servidor: não se reaproveita
    if (mesmoCliente && this.token && this.modo() === 'ver' && this.vigente() && !this.passando()) return;
    if (this.token) this.largarOAcesso();
    this.clienteId.set(clienteId);
    this.encerrado.set(false);
    const meu = ++this.pedido;
    this.abrindoCliente = clienteId;
    this.equipe.abrirAcessoParaVer(clienteId).subscribe({
      next: (a) => {
        // Pedido velho (outro cliente, ou a ficha já saiu): este acesso nunca vai ser usado, então se encerra
        if (this.destruido || meu !== this.pedido) return this.encerrarAcesso(a.token);
        this.abrindoCliente = null;
        this.guardar(a, true);
      },
      error: (e: unknown) => {
        if (meu !== this.pedido) return;
        this.abrindoCliente = null;
        this.erro.set(mensagemErro(e, 'Não foi possível abrir o acesso a este cliente.'));
      },
    });
  }

  // O pai da ficha avisa o cliente da rota: se mudou (a ficha de outro cliente, sem passar por uma aba), o acesso do anterior se encerra
  // `reabrir`: a rota nova é uma aba que usa o acesso (o componente da aba é reaproveitado e não roda o ngOnInit de novo), então já abre o de leitura do cliente novo
  clienteDaRota(clienteId: number, reabrir: boolean): void {
    const atual = this.clienteId();
    if (this.destruido || atual === null || atual === clienteId) return;
    this.pedido++;
    this.abrindoCliente = null;
    this.largarOAcesso();
    this.clienteId.set(null);
    this.encerrado.set(false);
    if (reabrir) this.abrir(clienteId);
  }

  private vigente(): boolean {
    return Number.isNaN(this.expiraEm) || Date.now() < this.expiraEm;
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
    // O que valia quando o pedido saiu: se o pedido de abertura, o token ou o cliente mudaram até a resposta (trocou de aba ou de cliente), o editar que chega não é deste acesso
    const [pedido, token, cliente] = [this.pedido, this.token, this.clienteId()];
    this.http.post<AcessoAberto>('/api/equipe/acesso-atual/editar', { motivo }, { context: this.httpContext() }).subscribe({
      next: (a) => {
        // Saiu da aba com o pedido em voo: o acesso de editar recém-aberto não pode ficar órfão
        if (this.destruido || pedido !== this.pedido || token !== this.token || cliente !== this.clienteId()) {
          this.passando.set(false);
          return this.encerrarAcesso(a.token);
        }
        this.passando.set(false);
        // O servidor já encerrou o acesso de leitura ao abrir o de editar: não há o que encerrar de novo
        this.guardar(a, false);
        depois?.();
      },
      error: (e: unknown) => {
        this.passando.set(false);
        this.erroAoEditar.set(mensagemErro(e, 'Não foi possível passar a editar.'));
      },
    });
  }

  private guardar(a: AcessoAberto, encerrarOAnterior: boolean): void {
    // Nenhum token é sobrescrito sem ser encerrado (a não ser o de leitura que o servidor mesmo encerrou ao abrir o de editar)
    if (encerrarOAnterior && this.token && this.token !== a.token) this.encerrarAcesso(this.token);
    this.token = a.token;
    this.expiraEm = Date.parse(a.expira_em);
    this.modo.set(a.modo);
    this.agendarVencimento(a.expira_em);
  }

  private agendarVencimento(expiraEm: string): void {
    if (this.vence) clearTimeout(this.vence);
    const ms = Date.parse(expiraEm) - Date.now();
    if (!Number.isFinite(ms)) return;
    this.vence = setTimeout(
      () => {
        this.expiraEm = Number.NaN;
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
    this.expiraEm = Number.NaN;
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
