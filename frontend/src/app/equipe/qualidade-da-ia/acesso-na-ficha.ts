import { HttpClient, HttpContext } from '@angular/common/http';
import { Injectable, OnDestroy, inject, signal } from '@angular/core';
import { AcessoAberto, ModoDoAcesso } from '../../core/api';
import { TOKEN_DO_CONTEXTO } from '../../core/token-do-contexto';
import { mensagemErro } from '../../shared/erro';
import { EquipeService } from '../equipe.service';

// Spec O, O2 (D7): a aba de um cliente na ficha opera o cliente pela sessão de acesso da F4 (auditada). Abre o acesso `ver` ao entrar na aba; "Passar a editar" pede o motivo e usa a
// rota do próprio acesso (que encerra o `ver` e abre um `editar`). O token fica só neste campo privado: nunca vai para um signal, para o AuthService, para o armazenamento do navegador
// nem para a rota. Quem usa o acesso pede o contexto HTTP aqui (`httpContext`), e sem acesso aberto a chamada falha em vez de cair no token da equipe. Ao sair da aba o acesso se encerra.
@Injectable()
export class AcessoNaFicha implements OnDestroy {
  private readonly equipe = inject(EquipeService);
  private readonly http = inject(HttpClient);

  private token: string | null = null;

  readonly modo = signal<ModoDoAcesso | null>(null);
  readonly erro = signal<string | null>(null);
  readonly passando = signal(false);
  readonly erroAoEditar = signal<string | null>(null);

  abrir(clienteId: number): void {
    this.erro.set(null);
    this.equipe.abrirAcessoParaVer(clienteId).subscribe({
      next: (a) => this.guardar(a),
      error: (e: unknown) => this.erro.set(mensagemErro(e, 'Não foi possível abrir o acesso a este cliente.')),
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
  }

  ngOnDestroy(): void {
    if (!this.token) return;
    const contexto = this.httpContext();
    this.token = null;
    this.modo.set(null);
    // Encerra o acesso ao sair da aba (fica registrado na auditoria do cliente); se falhar, ele vence sozinho
    this.http.delete<void>('/api/equipe/acesso-atual', { context: contexto }).subscribe({ error: () => undefined });
  }
}
