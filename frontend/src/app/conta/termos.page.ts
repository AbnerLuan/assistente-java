import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { AceiteDoCliente, TermoVigente } from '../core/api';
import { Avisos } from '../shared/avisos';
import { mensagemErro } from '../shared/erro';
import { ContaService } from './conta.service';

// Spec C1, D8: o cliente lê os documentos vigentes e vê o que já aceitou; o responsável aceita. O servidor decide quem
// pode (403 "responsavel" para os outros usuários).
@Component({
  selector: 'app-termos-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .termos__lista {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-md);
      list-style: none;
      margin: 0;
      padding: 0;
    }
    .termos__lista li {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--otz-space-sm);
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Termos</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Os documentos do serviço. O termo de conexão do WhatsApp precisa estar aceito antes de conectar o número.
        </p>
      </div>
    </header>

    @if (carregando()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__titulo">Carregando os termos</p></div>
    } @else if (erroCarga(); as mensagem) {
      <div class="otz-estado" role="alert" data-erro-carga>
        <p class="otz-estado__titulo">Não conseguimos carregar os termos</p>
        <p class="otz-estado__texto">{{ mensagem }}</p>
        <button class="otz-botao otz-botao--secundario" type="button" (click)="carregar()">Tentar de novo</button>
      </div>
    } @else {
      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
        </div>
      }
      <section class="otz-card" aria-labelledby="termos-lista">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="termos-lista">Documentos vigentes</h2>
        </div>
        <ul class="termos__lista">
          @for (t of termos(); track t.documento) {
            <li data-termo [attr.data-documento]="t.documento">
              <strong>{{ t.titulo }}</strong> <span class="otz-tag otz-tag--neutra">versão {{ t.versao }}</span>
              @if (aceito(t)) {
                <span class="otz-tag otz-tag--sucesso" data-aceito>Aceito</span>
              } @else {
                <span class="otz-tag otz-tag--externo" data-pendente>Pendente</span>
              }
              <a class="otz-botao otz-botao--secundario" data-ler [routerLink]="['/termos', t.documento, t.versao]" target="_blank" rel="noopener">Ler</a>
            </li>
          }
        </ul>
        @if (pendentes().length) {
          <div class="otz-secao__acoes">
            <button class="otz-botao" type="button" data-aceitar [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null" (click)="aceitar()">
              {{ enviando() ? 'Registrando…' : 'Li e aceito os documentos pendentes' }}
            </button>
          </div>
        } @else if (termos().length) {
          <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-em-dia>
            <i class="pi pi-check-circle" aria-hidden="true"></i><span>Todos os documentos vigentes estão aceitos.</span>
          </div>
        }
      </section>
    }
  `,
})
export class TermosPage {
  private readonly servico = inject(ContaService);
  private readonly avisos = inject(Avisos);

  protected readonly termos = signal<TermoVigente[]>([]);
  private readonly aceites = signal<AceiteDoCliente[]>([]);
  protected readonly carregando = signal(true);
  protected readonly erroCarga = signal<string | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly enviando = signal(false);

  protected readonly pendentes = computed(() => this.termos().filter((t) => !this.aceito(t)));

  constructor() {
    this.carregar();
  }

  protected aceito(t: TermoVigente): boolean {
    // Como o servidor (RegistroDeAceites.emDia): a vigente aceita, ou uma versão anterior aceita e a vigente não exige novo aceite
    const doDocumento = this.aceites().filter((a) => a.documento === t.documento);
    return doDocumento.some((a) => a.versao === t.versao) || (!t.exige_novo_aceite && doDocumento.length > 0);
  }

  protected carregar(): void {
    this.carregando.set(true);
    this.erroCarga.set(null);
    forkJoin({ termos: this.servico.termos(), aceites: this.servico.aceites() }).subscribe({
      next: ({ termos, aceites }) => {
        this.termos.set(termos);
        this.aceites.set(aceites);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.carregando.set(false);
        this.erroCarga.set(mensagemErro(e, 'Não foi possível carregar os termos.'));
      },
    });
  }

  protected aceitar(): void {
    if (this.enviando()) return;
    const docs = this.pendentes().map((t) => ({ documento: t.documento, versao: t.versao }));
    if (!docs.length) return;
    this.enviando.set(true);
    this.erro.set(null);
    this.servico.aceitar(docs).subscribe({
      next: () => {
        this.enviando.set(false);
        this.avisos.sucesso('Aceite registrado.');
        this.carregar();
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        this.erro.set(
          e instanceof HttpErrorResponse && e.status === 403
            ? 'Só o responsável pela conta pode aceitar os documentos.'
            : mensagemErro(e, 'Não foi possível registrar o aceite.'),
        );
      },
    });
  }
}
