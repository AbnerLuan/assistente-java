import { ChangeDetectionStrategy, Component, inject, signal, viewChild } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { DatePipe } from '@angular/common';
import { ComAlteracoesPendentes } from '../shared/alteracoes-pendentes.guard';
import { Confirmacao } from '../shared/confirmacao';
import { mensagemErro } from '../shared/erro';
import { UsuariosPage } from '../usuarios/usuarios.page';
import { EquipeService, PessoaDaEquipe } from './equipe.service';

// O que o servidor devolve em código vira frase para o dono.
export function erroDasPessoas(e: unknown): string {
  const status = e instanceof HttpErrorResponse ? e.status : 0;
  const detail = e instanceof HttpErrorResponse && typeof e.error?.detail === 'string' ? e.error.detail : '';
  if (status === 403 && detail === 'administrador') return 'Só o dono da equipe cria e altera as pessoas da equipe.';
  if (status === 403) return 'Só a equipe acessa esta tela.';
  if (status === 409) return 'Esse login já é de outra pessoa (da equipe ou de um usuário do painel). Escolha outro.';
  if (status === 404) return 'Essa pessoa não está mais na equipe.';
  if (status === 422 && detail === 'login_invalido') return 'O login precisa ter de 3 a 60 caracteres: letras sem acento, números e . _ @ -';
  if (status === 422 && detail === 'nome_invalido') return 'Informe o nome (até 80 caracteres).';
  if (status === 422 && detail === 'dono_nao_se_altera') return 'O dono não se desativa nem tem a senha redefinida por aqui.';
  if (status === 422 && detail === 'membro_inativo') return 'Reative a pessoa antes de gerar uma senha nova.';
  return mensagemErro(e, 'Não foi possível salvar. Tente de novo.');
}

interface SenhaMostrada {
  nome: string;
  login: string;
  senha: string;
}

// Spec U5, U24 (caminho a): uma tela só para as duas listas de pessoas. A equipe do Deu Retorno (vale para todos os clientes; antes só se criava pela linha de comando) e os usuários da conta
// da instalação (a tela de /usuarios, embutida). Só o dono altera a equipe. A senha provisória aparece só na resposta que a cria ou redefine; o servidor guarda apenas o hash.
@Component({
  selector: 'app-pessoas-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, RouterLink, UsuariosPage],
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .pessoas__linha {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--otz-space-md);
      padding-block: var(--otz-space-sm);
      border-top: var(--otz-border-width-thin) solid var(--otz-color-border-subtle);
    }
    .pessoas__linha p {
      margin: var(--otz-space-2xs) 0 0;
    }
    .pessoas__linha .otz-tag {
      margin-left: var(--otz-space-xs);
    }
    .pessoas__acoes {
      display: flex;
      flex-wrap: nowrap;
      gap: var(--otz-space-xs);
    }
    .pessoas__formulario {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr));
      gap: var(--otz-space-md);
      align-items: end;
    }
    .pessoas__senha {
      font-family: var(--otz-font-family-mono, monospace);
      overflow-wrap: anywhere;
      user-select: all;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Pessoas</h1>
        <p class="otz-cabecalho-pagina__subtitulo">Quem usa o painel: a equipe do Deu Retorno e os usuários da conta da instalação.</p>
      </div>
    </header>

    <section class="otz-card" aria-labelledby="pessoas-equipe" data-secao="equipe">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="pessoas-equipe">Equipe do Deu Retorno</h2>
        <div class="otz-secao__contadores">
          @if (!semPermissao()) {
          <button class="otz-botao" type="button" data-novo-membro (click)="abrirNovo()"><i class="pi pi-plus" aria-hidden="true"></i>Novo membro</button>
          }
        </div>
      </div>
      <p class="otz-kpi__referencia">Vale para todos os clientes. Só o dono cria, desativa ou gera uma senha nova. </p>
      <p><a class="otz-botao otz-botao--secundario" data-quem-publica routerLink="/equipe/membros">Quem pode publicar a IA</a></p>
      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span></div>
      }
      @if (senha(); as s) {
        <div class="otz-mensagem otz-mensagem--alerta" role="status" data-senha-provisoria>
          <i class="pi pi-key" aria-hidden="true"></i>
          <span>
            Senha provisória de {{ s.nome }} ({{ s.login }}): <strong class="pessoas__senha" data-senha>{{ s.senha }}</strong>. Anote e passe agora: ela não aparece de novo. A pessoa troca no primeiro acesso.
          </span>
          <button class="otz-botao otz-botao--secundario" type="button" data-fechar-senha (click)="senha.set(null)">Já anotei</button>
        </div>
      }
      @if (novo()) {
        <form class="pessoas__formulario" data-form-membro (submit)="criar($event)">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="pessoa-nome">Nome</label>
            <input class="otz-campo__controle" id="pessoa-nome" maxlength="80" autocomplete="off" [value]="nome()" (input)="nome.set(valorDe($event))" />
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="pessoa-login">Login</label>
            <input class="otz-campo__controle" id="pessoa-login" maxlength="60" autocomplete="off" autocapitalize="off" spellcheck="false" [value]="login()" (input)="login.set(valorDe($event))" />
          </div>
          <div class="pessoas__acoes">
            <button class="otz-botao" type="submit" data-criar [disabled]="salvando()">Criar membro</button>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="novo.set(false)">Cancelar</button>
          </div>
        </form>
      }
      @for (p of pessoas(); track p.id) {
        <div class="pessoas__linha" [attr.data-pessoa]="p.login">
          <div>
            <strong>{{ p.nome }}</strong> <span class="otz-kpi__referencia">({{ p.login }})</span>
            <span class="otz-tag otz-tag--pequena" [class]="p.papel === 'dono' ? 'otz-tag--concluido' : 'otz-tag--neutra'">{{ p.papel === 'dono' ? 'Dono' : 'Equipe' }}</span>
            @if (!p.ativo) {
              <span class="otz-tag otz-tag--pequena otz-tag--erro" data-inativo>Desativado</span>
            }
            <p class="otz-kpi__referencia">
              @if (p.ultimo_login_em) {
                Último acesso: {{ p.ultimo_login_em | date: 'dd/MM/yyyy HH:mm' : 'America/Sao_Paulo' }}
              } @else {
                Ainda não entrou
              }
              @if (p.trocar_senha && p.ativo && p.papel !== 'dono') {
                · vai trocar a senha no próximo acesso
              }
            </p>
          </div>
          @if (p.papel !== 'dono') {
            <div class="pessoas__acoes">
              @if (p.ativo) {
                <button class="otz-botao otz-botao--secundario" type="button" data-nova-senha (click)="novaSenha(p)">Gerar senha nova</button>
                <button class="otz-botao otz-botao--secundario" type="button" data-desativar (click)="desativar(p)">Desativar</button>
              } @else {
                <button class="otz-botao otz-botao--secundario" type="button" data-reativar (click)="mudar(p, true)">Reativar</button>
              }
            </div>
          }
        </div>
      } @empty {
        @if (!erro()) {
          <p class="otz-kpi__referencia" data-vazio>Nenhum membro.</p>
        }
      }
    </section>

    <section class="otz-card" aria-labelledby="pessoas-usuarios" data-secao="usuarios">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="pessoas-usuarios">Usuários da conta da instalação</h2>
      </div>
      <p class="otz-kpi__referencia">Quem usa o painel dentro da conta da instalação (a demonstração), com a grade do que cada um vê e edita.</p>
      <app-usuarios-page [embutida]="true" />
    </section>
  `,
})
export class PessoasPage implements ComAlteracoesPendentes {
  private readonly servico = inject(EquipeService);
  private readonly confirmacao = inject(Confirmacao);
  private readonly usuarios = viewChild(UsuariosPage);

  protected readonly pessoas = signal<PessoaDaEquipe[]>([]);
  protected readonly erro = signal('');
  protected readonly senha = signal<SenhaMostrada | null>(null);
  protected readonly novo = signal(false);
  protected readonly nome = signal('');
  protected readonly login = signal('');
  protected readonly salvando = signal(false);
  // Quem não é o dono (403) não vê "Novo membro"
  protected readonly semPermissao = signal(false);

  constructor() {
    this.carregar();
  }

  alteracoesPendentes(): boolean {
    return this.usuarios()?.alteracoesPendentes() ?? false;
  }

  private carregar(): void {
    this.servico.pessoas().subscribe({
      next: (lista) => this.pessoas.set(lista),
      error: (e: unknown) => {
        this.semPermissao.set(e instanceof HttpErrorResponse && e.status === 403);
        this.erro.set(erroDasPessoas(e));
      },
    });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected abrirNovo(): void {
    this.erro.set('');
    this.nome.set('');
    this.login.set('');
    this.novo.set(true);
  }

  protected criar(evento: Event): void {
    evento.preventDefault();
    if (this.salvando()) return;
    this.erro.set('');
    this.salvando.set(true);
    this.servico.criarPessoa(this.login().trim(), this.nome().trim()).subscribe({
      next: (criada) => {
        this.salvando.set(false);
        this.novo.set(false);
        this.senha.set({ nome: criada.nome, login: criada.login, senha: criada.senha_provisoria });
        this.carregar();
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.erro.set(erroDasPessoas(e));
      },
    });
  }

  protected desativar(p: PessoaDaEquipe): void {
    this.confirmacao
      .perguntar({
        titulo: `Desativar ${p.nome}?`,
        mensagem: 'A pessoa sai do painel na hora e não entra mais até ser reativada. Nada do que ela fez se perde.',
        confirmar: 'Desativar',
        perigo: true,
      })
      .subscribe((sim) => {
        if (sim) this.mudar(p, false);
      });
  }

  protected mudar(p: PessoaDaEquipe, ativo: boolean): void {
    this.erro.set('');
    this.servico.mudarAtivo(p.id, ativo).subscribe({
      next: (atual) => this.pessoas.update((lista) => lista.map((x) => (x.id === atual.id ? atual : x))),
      error: (e: unknown) => this.erro.set(erroDasPessoas(e)),
    });
  }

  protected novaSenha(p: PessoaDaEquipe): void {
    this.confirmacao
      .perguntar({
        titulo: `Gerar uma senha nova para ${p.nome}?`,
        mensagem: 'A senha de hoje deixa de valer e a pessoa sai de onde estiver. Você vê a senha nova uma vez só.',
        confirmar: 'Gerar senha nova',
      })
      .subscribe((sim) => {
        if (!sim) return;
        this.erro.set('');
        this.servico.novaSenhaDaPessoa(p.id).subscribe({
          next: (r) => {
            this.senha.set({ nome: p.nome, login: p.login, senha: r.senha_provisoria });
            this.carregar();
          },
          error: (e: unknown) => this.erro.set(erroDasPessoas(e)),
        });
      });
  }
}
