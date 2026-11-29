import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { ClienteDoSuporte, TermoVigente } from '../core/api';
import { ContaService } from '../conta/conta.service';
import { Avisos } from '../shared/avisos';
import { mensagemErro } from '../shared/erro';
import { EquipeService } from './equipe.service';
import { nomeDoCliente } from '../core/nome-do-cliente';

// Spec C1, D8: o aceite "por escrito no WhatsApp" que a equipe registra pelo cliente, com a evidência.
@Component({
  selector: 'app-aceite-manual-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .aceite__form {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      max-width: 26.25rem;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Registrar aceite</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Registra o aceite que o cliente deu por escrito (por exemplo, no WhatsApp), com a evidência.
        </p>
      </div>
    </header>

    <section class="otz-card" aria-labelledby="aceite-dados">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="aceite-dados">Aceite do cliente</h2>
      </div>
      @if (erroTermos()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-termos>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erroTermos() }}</span>
        </div>
      }
      <form class="aceite__form" novalidate (submit)="$event.preventDefault(); registrar()">
        @if (erro()) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
            <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
          </div>
        }
        @if (feito()) {
          <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-feito>
            <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ feito() }}</span>
          </div>
        }
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="aceite-busca">Buscar cliente pelo nome</label>
          <input class="otz-campo__controle" id="aceite-busca" autocomplete="off" placeholder="Parte do nome" [value]="busca()" (input)="busca.set(valorDe($event))" />
        </div>
        <div class="otz-campo" [class.otz-campo--invalido]="invalido('cliente')">
          <label class="otz-campo__rotulo" for="aceite-cliente">Cliente</label>
          <select class="otz-campo__controle" id="aceite-cliente" required (change)="cliente.set(valorDe($event))" [attr.aria-invalid]="invalido('cliente') ? true : null">
            <option value="">Escolha o cliente</option>
            @for (c of clientesFiltrados(); track c.id) {
              <option [value]="'' + c.id" [selected]="cliente() === '' + c.id">{{ nome(c.nome) }}</option>
            }
          </select>
          @if (erroClientes()) {
            <p class="otz-campo__erro" data-erro-clientes><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ erroClientes() }}</span></p>
          }
          @if (linkSemCliente() && cliente() === doLink) {
            <p class="otz-campo__erro" data-link-sem-cliente><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Cliente do link não encontrado.</span></p>
          } @else if (invalido('cliente')) {
            <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Escolha o cliente.</span></p>
          }
        </div>
        <div class="otz-campo" [class.otz-campo--invalido]="invalido('documento')">
          <label class="otz-campo__rotulo" for="aceite-documento">Documento</label>
          <select class="otz-campo__controle" id="aceite-documento" (change)="documento.set(valorDe($event))">
            <option value="">Escolha o documento</option>
            @for (t of termos(); track t.documento) {
              <option [value]="t.documento" [selected]="documento() === t.documento">{{ t.titulo }} (versão {{ t.versao }})</option>
            }
          </select>
          @if (invalido('documento')) {
            <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Escolha o documento.</span></p>
          }
        </div>
        <div class="otz-campo" [class.otz-campo--invalido]="invalido('evidencia')">
          <label class="otz-campo__rotulo" for="aceite-evidencia">Evidência</label>
          <input class="otz-campo__controle" id="aceite-evidencia" maxlength="500" autocomplete="off" required
            placeholder="WhatsApp da Ju, 25/11 14:02" [value]="evidencia()" (input)="evidencia.set(valorDe($event))"
            [attr.aria-invalid]="invalido('evidencia') ? true : null" />
          @if (invalido('evidencia')) {
            <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Descreva onde e quando o cliente aceitou.</span></p>
          }
        </div>
        <div class="otz-secao__acoes">
          <button class="otz-botao" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null">
            {{ enviando() ? 'Registrando…' : 'Registrar aceite' }}
          </button>
        </div>
      </form>
    </section>
  `,
})
export class AceiteManualPage {
  private readonly equipe = inject(EquipeService);
  private readonly conta = inject(ContaService);
  private readonly avisos = inject(Avisos);

  protected readonly termos = signal<TermoVigente[]>([]);
  protected readonly erroTermos = signal<string | null>(null);
  protected readonly cliente = signal('');
  protected readonly clientes = signal<ClienteDoSuporte[]>([]);
  protected readonly erroClientes = signal<string | null>(null);
  protected readonly busca = signal('');
  protected doLink = '';
  // A busca por nome não tira da lista o cliente já escolhido (senão o campo "perderia" a escolha).
  protected readonly clientesFiltrados = computed(() => {
    const termo = this.busca().trim().toLocaleLowerCase('pt-BR');
    return this.clientes().filter((c) => !termo || nomeDoCliente(c.nome).toLocaleLowerCase('pt-BR').includes(termo) || '' + c.id === this.cliente());
  });
  protected readonly documento = signal('');
  protected readonly evidencia = signal('');
  protected readonly tentou = signal(false);
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly nome = nomeDoCliente;
  protected readonly feito = signal<string | null>(null);

  constructor() {
    const doLink = inject(ActivatedRoute).snapshot.queryParamMap.get('cliente');
    if (doLink && /^\d+$/.test(doLink)) {
      this.cliente.set(doLink);
      this.doLink = doLink;
    }
    this.equipe.clientesDoSuporte().subscribe({
      next: (c) => this.clientes.set(c),
      error: (e: unknown) => this.erroClientes.set(mensagemErro(e, 'Não foi possível carregar os clientes.')),
    });
    this.conta.termos().subscribe({
      next: (t) => this.termos.set(t),
      error: (e: unknown) => this.erroTermos.set(mensagemErro(e, 'Não foi possível carregar os documentos.')),
    });
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLInputElement | HTMLSelectElement).value;
  }

  private idDoCliente(): number | null {
    const t = this.cliente().trim();
    return /^[1-9]\d{0,15}$/.test(t) ? Number(t) : null;
  }

  // Só se registra aceite de cliente que está na lista lida da API (o id do link, sozinho, não basta).
  protected clienteConhecido(): boolean {
    const id = this.idDoCliente();
    return id !== null && this.clientes().some((c) => c.id === id);
  }

  protected linkSemCliente(): boolean {
    return this.doLink !== '' && this.clientes().length > 0 && !this.clientes().some((c) => '' + c.id === this.doLink);
  }

  protected invalido(campo: 'cliente' | 'documento' | 'evidencia'): boolean {
    if (!this.tentou()) return false;
    if (campo === 'cliente') return this.idDoCliente() === null || !this.clienteConhecido();
    if (campo === 'documento') return !this.termos().some((t) => t.documento === this.documento());
    return !this.evidencia().trim();
  }

  protected registrar(): void {
    if (this.enviando()) return;
    this.tentou.set(true);
    this.feito.set(null);
    const id = this.idDoCliente();
    const termo = this.termos().find((t) => t.documento === this.documento());
    if (id === null || !this.clienteConhecido() || !termo || !this.evidencia().trim()) {
      this.erro.set('Corrija os campos marcados.');
      return;
    }
    this.erro.set(null);
    this.enviando.set(true);
    this.equipe
      .registrarAceite(id, { documento: termo.documento, versao: termo.versao, evidencia: this.evidencia().trim() })
      .subscribe({
        next: () => {
          const nomeDoAceite = nomeDoCliente(this.clientes().find((c) => c.id === id)?.nome) || `número ${id}`;
          this.enviando.set(false);
          this.feito.set(`Aceite de "${termo.titulo}" (versão ${termo.versao}) registrado para ${nomeDoAceite}.`);
          this.avisos.sucesso('Aceite registrado.');
          this.documento.set('');
          this.evidencia.set('');
          this.tentou.set(false);
        },
        error: (e: unknown) => {
          this.enviando.set(false);
          this.erro.set(mensagemErro(e, 'Não foi possível registrar o aceite.'));
        },
      });
  }
}
