import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { ClienteCriado } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { EquipeService } from './equipe.service';

const EMAIL_DE_LOGIN = /^[a-z0-9._@-]{3,60}$/;

// Spec C1, D12: a equipe cria o cliente e o primeiro usuário. A senha temporária aparece uma vez, só nesta tela:
// fica num signal do componente (nunca no serviço, no armazenamento do navegador, em log ou na URL) e some ao sair.
@Component({
  selector: 'app-novo-cliente-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .novo-cliente__senha {
      font-family: monospace;
      font-size: 1.25rem;
      overflow-wrap: anywhere;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Novo cliente</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          Cria o cliente e o primeiro usuário dele. A senha temporária aparece uma vez só.
        </p>
      </div>
    </header>

    @if (criado(); as c) {
      <section class="otz-card" aria-labelledby="novo-cliente-pronto" data-criado>
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="novo-cliente-pronto">Cliente criado</h2>
        </div>
        @if (c.senha_temporaria) {
          <div class="otz-mensagem otz-mensagem--info" role="status">
            <i class="pi pi-info-circle" aria-hidden="true"></i>
            <span>Passe a senha ao cliente agora: ela não será mostrada de novo e não fica guardada em lugar nenhum. No primeiro acesso a senha será trocada.</span>
          </div>
        } @else {
          <div class="otz-mensagem otz-mensagem--info" role="status" data-convite>
            <i class="pi pi-envelope" aria-hidden="true"></i>
            <span>Convite enviado para {{ c.login }}. A pessoa define a própria senha pelo link do e-mail (vale por 72 horas).</span>
          </div>
        }
        <dl class="otz-grade">
          <div>
            <dt>Cliente</dt>
            <dd data-cliente-id>{{ c.cliente_id }}</dd>
          </div>
          <div>
            <dt>Login</dt>
            <dd data-login>{{ c.login }}</dd>
          </div>
          @if (c.senha_temporaria) {
            <div>
              <dt>Senha temporária</dt>
              <dd class="novo-cliente__senha" data-senha>{{ c.senha_temporaria }}</dd>
            </div>
          }
        </dl>
        @if (erroCopia()) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert">
            <i class="pi pi-times-circle" aria-hidden="true"></i
            ><span>Não foi possível copiar. Selecione a senha e copie à mão.</span>
          </div>
        }
        <div class="otz-secao__acoes">
          @if (c.senha_temporaria) {
            <button class="otz-botao" type="button" data-copiar (click)="copiar(c)">
              <i class="pi" [class]="copiado() ? 'pi-check' : 'pi-copy'" aria-hidden="true"></i
              >{{ copiado() ? 'Copiada' : 'Copiar senha' }}
            </button>
          }
          <a
            class="otz-botao otz-botao--secundario"
            data-aceite
            routerLink="/equipe/clientes/aceite"
            [queryParams]="{ cliente: c.cliente_id }"
            >Registrar aceite</a
          >
          <button class="otz-botao otz-botao--secundario" type="button" data-outro (click)="outro()">
            Criar outro cliente
          </button>
        </div>
      </section>
    } @else {
      <section class="otz-card" aria-labelledby="novo-cliente-dados">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="novo-cliente-dados">Dados do cliente</h2>
        </div>
        <form class="otz-grade" novalidate (submit)="$event.preventDefault(); criar()">
          @if (erro()) {
            <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
            </div>
          }
          <div class="otz-campo" [class.otz-campo--invalido]="invalido('nome')">
            <label class="otz-campo__rotulo" for="cliente-nome">Nome do negócio</label>
            <input class="otz-campo__controle" id="cliente-nome" maxlength="120" autocomplete="off" required
              [value]="nome()" (input)="nome.set(valorDe($event))" [attr.aria-invalid]="invalido('nome') ? true : null" />
            @if (invalido('nome')) {
              <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Informe o nome do negócio.</span></p>
            }
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cliente-nicho">Nicho</label>
            <select class="otz-campo__controle" id="cliente-nicho" (change)="nicho.set(valorDe($event))">
              <option value="estetica" selected>Estética</option>
            </select>
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="invalido('responsavel')">
            <label class="otz-campo__rotulo" for="cliente-responsavel">Nome do responsável</label>
            <input class="otz-campo__controle" id="cliente-responsavel" maxlength="120" autocomplete="off" required
              [value]="responsavel()" (input)="responsavel.set(valorDe($event))" [attr.aria-invalid]="invalido('responsavel') ? true : null" />
            @if (invalido('responsavel')) {
              <p class="otz-campo__erro"><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Informe o nome do responsável.</span></p>
            }
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="invalido('email')">
            <label class="otz-campo__rotulo" for="cliente-email">E-mail do responsável (será o login)</label>
            <input class="otz-campo__controle" id="cliente-email" type="email" maxlength="60" autocomplete="off" required
              [value]="email()" (input)="email.set(valorDe($event))" [attr.aria-invalid]="invalido('email') ? true : null" />
            @if (invalido('email')) {
              <p class="otz-campo__erro">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>Use um e-mail de 3 a 60 caracteres: letras sem acento, dígitos e . _ @ - (sem +).</span>
              </p>
            }
          </div>
          <div class="otz-secao__acoes">
            <button class="otz-botao" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null">
              {{ enviando() ? 'Criando…' : 'Criar cliente' }}
            </button>
          </div>
        </form>
      </section>
    }
  `,
})
export class NovoClientePage {
  private readonly servico = inject(EquipeService);

  protected readonly nome = signal('');
  protected readonly nicho = signal('estetica');
  protected readonly responsavel = signal('');
  protected readonly email = signal('');
  protected readonly tentou = signal(false);
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly criado = signal<ClienteCriado | null>(null);
  protected readonly copiado = signal(false);
  protected readonly erroCopia = signal(false);

  constructor() {
    // A senha não sobrevive à tela
    inject(DestroyRef).onDestroy(() => this.criado.set(null));
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected invalido(campo: 'nome' | 'responsavel' | 'email'): boolean {
    if (!this.tentou()) return false;
    if (campo === 'nome') return !this.nome().trim();
    if (campo === 'responsavel') return !this.responsavel().trim();
    return !EMAIL_DE_LOGIN.test(this.email().trim().toLowerCase());
  }

  protected criar(): void {
    if (this.enviando()) return;
    this.tentou.set(true);
    if (this.invalido('nome') || this.invalido('responsavel') || this.invalido('email')) {
      this.erro.set('Corrija os campos marcados.');
      return;
    }
    this.erro.set(null);
    this.enviando.set(true);
    this.servico
      .criarCliente({
        nome: this.nome().trim(),
        nicho: 'estetica',
        responsavel: { nome: this.responsavel().trim(), email: this.email().trim().toLowerCase() },
      })
      .subscribe({
        next: (c) => {
          this.enviando.set(false);
          this.criado.set(c);
        },
        error: (e: unknown) => {
          this.enviando.set(false);
          this.erro.set(
            e instanceof HttpErrorResponse && e.status === 409
              ? 'Esse e-mail já é login de outro usuário. Use outro.'
              : mensagemErro(e, 'Não foi possível criar o cliente.'),
          );
        },
      });
  }

  protected copiar(c: ClienteCriado): void {
    this.erroCopia.set(false);
    const clipboard = typeof navigator === 'undefined' ? undefined : navigator.clipboard;
    if (!clipboard) {
      this.erroCopia.set(true);
      return;
    }
    if (!c.senha_temporaria) return;
    clipboard.writeText(c.senha_temporaria).then(
      () => this.copiado.set(true),
      () => this.erroCopia.set(true),
    );
  }

  protected outro(): void {
    this.criado.set(null);
    this.copiado.set(false);
    this.erroCopia.set(false);
    this.nome.set('');
    this.responsavel.set('');
    this.email.set('');
    this.tentou.set(false);
  }
}
