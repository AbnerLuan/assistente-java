import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { Observable } from 'rxjs';
import { EuService } from '../core/eu.service';
import { mensagemErro } from '../shared/erro';
import {
  DESCRICAO_DO_PERFIL,
  EquipeService,
  PerfilConcedivel,
  PessoaDaEquipe,
  ROTULO_DO_PERFIL,
  mensagemDaEquipe,
} from './equipe.service';
import { PainelDoClienteService } from './painel-do-cliente.service';

const PERFIS: PerfilConcedivel[] = ['recepcao', 'gestao'];
const MAXIMO_DO_NOME = 80;
const EMAIL_VALIDO = /^\S+@\S+\.\S+$/;

// O convite que acabou de sair (spec E): só o e-mail. Nenhuma senha nem link aparece.
interface ConviteEnviado {
  email: string;
  reenvio: boolean;
}

// A senha que aparece uma vez (só a "senha nova" de quem já entrou): de quem é, e o texto. Só vive neste signal; sai da tela ao dispensar, ao sair da página ou ao gerar outra.
interface SenhaMostrada {
  nome: string;
  login: string;
  senha: string;
  nova: boolean;
}

function erroDaEquipe(e: unknown, padrao: string): string {
  if (e instanceof HttpErrorResponse) {
    const detalhe = (e.error as { detail?: unknown } | null)?.detail;
    const amigavel = mensagemDaEquipe(e.status, detalhe);
    if (amigavel) return amigavel;
    if (e.status === 422) return 'Confira o nome, o e-mail e o perfil e tente de novo.';
  }
  return mensagemErro(e, padrao);
}

// Equipe da clínica (spec P, P4, D16; E): só o responsável da conta. Convida por e-mail (a pessoa escolhe a própria senha pelo link), reenvia ou cancela o convite de quem ainda não entrou,
// muda o perfil (Recepção ou Gestão), desativa e gera senha nova para quem já entrou. Nunca mostra a grade de funções.
// A senha nova aparece uma vez, com "Copiar", e some; o convite nunca mostra senha. O servidor confere tudo de novo (limite, último responsável, acesso acima do seu).
@Component({
  selector: 'app-equipe-do-cliente',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Equipe</h1>
    <p class="otz-cabecalho-pagina__subtitulo" data-explicacao>
      Quem pode usar o painel. Cada pessoa recebe um convite por e-mail e escolhe a
      própria senha.
    </p>

    @if (conviteEnviado(); as c) {
      <section class="otz-card" aria-labelledby="equipe-enviado" role="status" data-convite-enviado>
        <h2 class="otz-secao__titulo" id="equipe-enviado">
          {{ c.reenvio ? 'Convite reenviado para ' : 'Convite enviado para ' }}
          <strong data-email-enviado>{{ c.email }}</strong>
        </h2>
        <p>
          A pessoa recebe um e-mail com um link para escolher a própria senha e entrar. O link vale
          por 72 horas e só pode ser usado uma vez.
        </p>
        <div class="otz-secao__acoes">
          <button
            type="button"
            class="otz-botao otz-botao--secundario cliente-alvo"
            data-entendi
            (click)="dispensarConvite()"
          >
            Entendi
          </button>
        </div>
      </section>
    }

    @if (senhaMostrada(); as s) {
      <section class="otz-card" aria-labelledby="equipe-senha" role="status" data-senha-temporaria>
        <h2 class="otz-secao__titulo" id="equipe-senha">
          {{ s.nova ? 'Senha nova de ' : 'Senha temporária de ' }}{{ s.nome }}
        </h2>
        <p>
          Anote ou copie agora: ela aparece só desta vez. A pessoa entra com
          <strong data-login>{{ s.login }}</strong> e troca a senha no primeiro acesso.
        </p>
        <p class="cliente-senha" data-senha>{{ s.senha }}</p>
        @if (erroCopia()) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="copia">
            <i class="pi pi-times-circle" aria-hidden="true"></i
            ><span>Não foi possível copiar. Selecione a senha e copie à mão.</span>
          </div>
        }
        <div class="otz-secao__acoes">
          <button type="button" class="otz-botao cliente-alvo" data-copiar (click)="copiar(s)">
            <i class="pi" [class]="copiada() ? 'pi-check' : 'pi-copy'" aria-hidden="true"></i
            >{{ copiada() ? 'Copiada' : 'Copiar senha' }}
          </button>
          <button
            type="button"
            class="otz-botao otz-botao--secundario cliente-alvo"
            data-anotei
            (click)="dispensarSenha()"
          >
            Já anotei
          </button>
        </div>
      </section>
    }

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="equipe">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
      </div>
    }

    <section class="otz-card" aria-labelledby="equipe-lista" data-lista>
      <div class="cliente-cabecalho">
        <h2 class="otz-secao__titulo" id="equipe-lista">Pessoas</h2>
        @if (podeMexer() && !conviteAberto()) {
          <button
            type="button"
            class="otz-botao cliente-alvo"
            data-abrir-convite
            aria-controls="equipe-convidar"
            (click)="abrirConvite()"
          >
            Convidar pessoa
          </button>
        }
      </div>
      @if (equipe.lista(); as pessoas) {
        <ul class="cliente-passos" data-pessoas>
          @for (p of pessoas; track p.id) {
            <li
              class="cliente-pessoa"
              [attr.data-pessoa]="p.id"
              [class.cliente-pessoa--inativa]="!p.ativo"
            >
              <div class="cliente-pessoa__quem">
                <div class="cliente-pessoa__estado" data-nome-e-etiquetas>
                  <strong data-nome>{{ p.nome }}</strong>
                  <span class="otz-tag otz-tag--pequena otz-tag--novo" data-perfil>{{
                    rotuloDe(p)
                  }}</span>
                  @if (!p.ativo) {
                    <span class="otz-tag otz-tag--pequena otz-tag--neutra" data-desativada
                      >Desativada</span
                    >
                  }
                  @if (p.convite_pendente) {
                    <span class="otz-tag otz-tag--pequena otz-tag--neutra" data-convite-pendente>{{
                      conviteVencido(p) ? 'Convite vencido' : 'Convite pendente'
                    }}</span>
                  }
                  @if (euMesmo(p)) {
                    <span class="otz-tag otz-tag--pequena" data-voce>Você</span>
                  }
                </div>
                <span class="otz-kpi__referencia" data-login>{{ p.login }}</span>
                <span class="otz-kpi__referencia" data-ultimo-acesso>{{ ultimoAcesso(p) }}</span>
              </div>
              @if (podeMexer() && !euMesmo(p)) {
                <div class="cliente-pessoa__acoes">
                  @if (p.perfil === 'recepcao' || p.perfil === 'gestao') {
                    <label class="otz-campo__rotulo" [for]="'perfil-' + p.id">Perfil</label>
                    <select
                      class="otz-campo__controle"
                      [id]="'perfil-' + p.id"
                      data-trocar-perfil
                      [disabled]="ocupado()"
                      (change)="mudarPerfil(p, valorDe($event))"
                    >
                      @for (perfil of perfis; track perfil) {
                        <option [value]="perfil" [selected]="perfil === p.perfil">
                          {{ rotulos[perfil] }}
                        </option>
                      }
                    </select>
                  }
                  @if (p.convite_pendente) {
                    <button
                      type="button"
                      class="otz-botao otz-botao--secundario cliente-alvo"
                      data-reenviar-convite
                      [disabled]="ocupado()"
                      (click)="reenviar(p)"
                    >
                      Reenviar convite
                    </button>
                    <button
                      type="button"
                      class="otz-botao otz-botao--secundario cliente-alvo"
                      data-cancelar-convite-da-pessoa
                      [disabled]="ocupado()"
                      (click)="cancelarConvite(p)"
                    >
                      Cancelar convite
                    </button>
                  } @else if (confirmando() === p.id) {
                    <p class="otz-kpi__referencia" data-confirmacao>
                      Desativar {{ p.nome }}? A pessoa sai do painel na hora.
                    </p>
                    <button
                      type="button"
                      class="otz-botao cliente-alvo"
                      data-confirmar-desativar
                      [disabled]="ocupado()"
                      (click)="desativar(p)"
                    >
                      Desativar
                    </button>
                    <button
                      type="button"
                      class="otz-botao otz-botao--secundario cliente-alvo"
                      data-cancelar
                      (click)="confirmando.set(null)"
                    >
                      Cancelar
                    </button>
                  } @else {
                    @if (p.ativo) {
                      <!-- U21c: a única pessoa responsável não se desativa (o servidor recusa com 409); a lista já diz quem pode -->
                      @if (p.pode_desativar !== false) {
                        <button
                          type="button"
                          class="otz-botao otz-botao--secundario cliente-alvo"
                          data-desativar
                          [disabled]="ocupado()"
                          (click)="confirmando.set(p.id)"
                        >
                          Desativar
                        </button>
                      }
                    } @else {
                      <button
                        type="button"
                        class="otz-botao otz-botao--secundario cliente-alvo"
                        data-reativar
                        [disabled]="ocupado()"
                        (click)="reativar(p)"
                      >
                        Reativar
                      </button>
                    }
                    <button
                      type="button"
                      class="otz-botao otz-botao--secundario cliente-alvo"
                      data-senha-nova
                      [disabled]="ocupado()"
                      (click)="gerarSenha(p)"
                    >
                      Gerar senha nova
                    </button>
                  }
                </div>
              }
            </li>
          }
        </ul>
      } @else if (equipe.falhou()) {
        <p class="otz-kpi__referencia" data-indisponivel>
          Não foi possível ler a equipe agora. Tente de novo em instantes.
        </p>
      } @else {
        <p class="otz-kpi__referencia" data-carregando>Carregando…</p>
      }
    </section>

    @if (podeMexer() && conviteAberto()) {
      <section class="otz-card" id="equipe-convidar" aria-labelledby="equipe-convidar-titulo" data-convidar>
        <h2 class="otz-secao__titulo" id="equipe-convidar-titulo">Convidar pessoa</h2>
        <p class="otz-kpi__referencia" data-explicacao-convite>
          A pessoa recebe um e-mail com um link para escolher a própria senha e entrar no painel.
          O link vale por 72 horas.
        </p>
        <form class="otz-grade" novalidate (submit)="$event.preventDefault(); convidar()" data-form>
          @if (erroDoConvite()) {
            <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="convite">
              <i class="pi pi-times-circle" aria-hidden="true"></i
              ><span>{{ erroDoConvite() }}</span>
            </div>
          }
          <div class="otz-campo" [class.otz-campo--invalido]="nomeComErro()">
            <label class="otz-campo__rotulo" for="equipe-nome">Nome</label>
            <input
              class="otz-campo__controle"
              id="equipe-nome"
              type="text"
              autocomplete="off"
              [maxLength]="maximoDoNome"
              [attr.aria-invalid]="nomeComErro() ? 'true' : null"
              [value]="nome()"
              (input)="nome.set(valorDe($event))"
              (blur)="nomeTocado.set(true)"
            />
            @if (nomeComErro()) {
              <p class="otz-campo__erro" data-erro-nome>
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>Escreva o nome da pessoa.</span>
              </p>
            }
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="emailComErro()">
            <label class="otz-campo__rotulo" for="equipe-email">E-mail</label>
            <input
              class="otz-campo__controle"
              id="equipe-email"
              type="email"
              autocomplete="off"
              inputmode="email"
              [attr.aria-invalid]="emailComErro() ? 'true' : null"
              [value]="email()"
              (input)="email.set(valorDe($event))"
              (blur)="emailTocado.set(true)"
            />
            @if (emailComErro()) {
              <p class="otz-campo__erro" data-erro-email>
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>Confira o e-mail.</span>
              </p>
            } @else {
              <p class="otz-kpi__referencia">A pessoa entra no painel com este e-mail.</p>
            }
          </div>
          <fieldset class="otz-campo cliente-perfis" data-perfis>
            <legend class="otz-campo__rotulo">O que a pessoa faz</legend>
            <div class="cliente-perfis__cartoes">
              @for (perfil of perfis; track perfil) {
                <label
                  class="cliente-perfil"
                  [class.cliente-perfil--escolhido]="perfilEscolhido() === perfil"
                  [attr.data-perfil-opcao]="perfil"
                >
                  <input
                    type="radio"
                    name="equipe-perfil"
                    [value]="perfil"
                    [checked]="perfilEscolhido() === perfil"
                    (change)="perfilEscolhido.set(perfil)"
                  />
                  <span class="cliente-perfil__texto"
                    ><strong>{{ rotulos[perfil] }}</strong
                    ><span>{{ descricoes[perfil] }}</span></span
                  >
                </label>
              }
            </div>
          </fieldset>
          <div class="otz-secao__acoes">
            <button
              type="submit"
              class="otz-botao cliente-alvo"
              data-convidar-enviar
              [disabled]="ocupado()"
            >
              {{ ocupado() ? 'Convidando…' : 'Enviar convite' }}
            </button>
            <button
              type="button"
              class="otz-botao otz-botao--secundario cliente-alvo"
              data-cancelar-convite
              (click)="fecharConvite()"
            >
              Cancelar
            </button>
          </div>
        </form>
      </section>
    }
  `,
})
export class EquipePage {
  protected readonly equipe = inject(EquipeService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly eu = inject(EuService);
  private readonly documento = inject(DOCUMENT);

  protected readonly perfis = PERFIS;
  protected readonly rotulos = ROTULO_DO_PERFIL;
  protected readonly descricoes = DESCRICAO_DO_PERFIL;
  protected readonly maximoDoNome = MAXIMO_DO_NOME;

  protected readonly nome = signal('');
  protected readonly email = signal('');
  protected readonly perfilEscolhido = signal<PerfilConcedivel>('recepcao');
  protected readonly ocupado = signal(false);
  // W3: o formulário de convite abre pelo botão "Convidar pessoa" (em uma coluna)
  protected readonly conviteAberto = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly erroDoConvite = signal<string | null>(null);
  protected readonly confirmando = signal<number | null>(null);
  protected readonly senhaMostrada = signal<SenhaMostrada | null>(null);
  protected readonly conviteEnviado = signal<ConviteEnviado | null>(null);
  protected readonly copiada = signal(false);
  protected readonly erroCopia = signal(false);

  // A equipe da operação em acesso "ver" só lê: o servidor recusaria, e o botão nem aparece
  protected readonly podeMexer = computed(() => this.painel.painel()?.ver_como?.modo !== 'ver');
  // D9: o erro vem escrito, sob o campo, ao sair dele; o botão fica sempre ativo e, com erro, leva o foco ao campo
  protected readonly nomeTocado = signal(false);
  protected readonly emailTocado = signal(false);
  protected readonly nomeComErro = computed(() => this.nomeTocado() && !this.nome().trim());
  protected readonly emailComErro = computed(
    () => this.emailTocado() && !EMAIL_VALIDO.test(this.email().trim()),
  );
  protected readonly podeConvidar = computed(
    () => !!this.nome().trim() && EMAIL_VALIDO.test(this.email().trim()),
  );

  constructor() {
    this.equipe.carregar();
    // A senha nunca fica para depois: ao sair da tela, some
    inject(DestroyRef).onDestroy(() => {
      this.senhaMostrada.set(null);
      this.conviteEnviado.set(null);
      this.equipe.limpar();
    });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected euMesmo(p: PessoaDaEquipe): boolean {
    const id = this.eu.eu()?.id;
    return typeof id === 'number' && id === p.id;
  }

  protected rotuloDe(p: PessoaDaEquipe): string {
    return ROTULO_DO_PERFIL[p.perfil] ?? 'Personalizado';
  }

  protected conviteVencido(p: PessoaDaEquipe): boolean {
    const fim = p.convite_expira_em ? new Date(p.convite_expira_em).getTime() : NaN;
    return !Number.isNaN(fim) && fim <= Date.now();
  }

  protected dispensarConvite(): void {
    this.conviteEnviado.set(null);
  }

  protected ultimoAcesso(p: PessoaDaEquipe): string {
    // Q1 (A6): quem está logado agora acabou de acessar, mesmo que o login pelo link do e-mail ou pelo Google não tenha gravado a data
    if (this.euMesmo(p)) return 'Último acesso: hoje';
    if (!p.ultimo_login_em) return 'Ainda não entrou';
    const data = new Date(p.ultimo_login_em);
    return Number.isNaN(data.getTime())
      ? 'Entrou antes'
      : `Último acesso: ${data.toLocaleDateString('pt-BR')}`;
  }

  protected abrirConvite(): void {
    this.conviteAberto.set(true);
  }

  protected fecharConvite(): void {
    this.conviteAberto.set(false);
    this.nome.set('');
    this.email.set('');
    this.nomeTocado.set(false);
    this.emailTocado.set(false);
    this.erroDoConvite.set(null);
    this.perfilEscolhido.set('recepcao');
  }

  protected convidar(): void {
    if (this.ocupado()) return;
    if (!this.podeConvidar()) {
      // Mostra o erro de quem falta e leva o foco ao primeiro campo com problema; nada é enviado
      this.nomeTocado.set(true);
      this.emailTocado.set(true);
      const campo = !this.nome().trim() ? 'equipe-nome' : 'equipe-email';
      this.documento.getElementById(campo)?.focus();
      return;
    }
    this.ocupado.set(true);
    this.erroDoConvite.set(null);
    const nome = this.nome().trim();
    this.equipe.convidar(nome, this.email().trim(), this.perfilEscolhido()).subscribe({
      next: (convite) => {
        this.ocupado.set(false);
        this.senhaMostrada.set(null);
        this.conviteEnviado.set({ email: convite.email, reenvio: false });
        this.fecharConvite();
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.erroDoConvite.set(erroDaEquipe(e, 'Não foi possível convidar. Tente de novo.'));
      },
    });
  }

  protected mudarPerfil(p: PessoaDaEquipe, perfil: string): void {
    if (perfil === p.perfil || !PERFIS.includes(perfil as PerfilConcedivel)) return;
    this.agir(this.equipe.mudar(p.id, { perfil: perfil as PerfilConcedivel }), 'mudar o perfil');
  }

  protected desativar(p: PessoaDaEquipe): void {
    this.confirmando.set(null);
    this.agir(this.equipe.mudar(p.id, { ativo: false }), 'desativar');
  }

  protected reativar(p: PessoaDaEquipe): void {
    this.agir(this.equipe.mudar(p.id, { ativo: true }), 'reativar');
  }

  protected reenviar(p: PessoaDaEquipe): void {
    this.ocupado.set(true);
    this.erro.set(null);
    this.equipe.reenviarConvite(p.id).subscribe({
      next: (convite) => {
        this.ocupado.set(false);
        this.conviteEnviado.set({ email: convite.email, reenvio: true });
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.erro.set(erroDaEquipe(e, 'Não foi possível reenviar o convite. Tente de novo.'));
      },
    });
  }

  protected cancelarConvite(p: PessoaDaEquipe): void {
    this.conviteEnviado.set(null);
    this.agir(this.equipe.cancelarConvite(p.id), 'cancelar o convite');
  }

  protected gerarSenha(p: PessoaDaEquipe): void {
    this.ocupado.set(true);
    this.erro.set(null);
    this.equipe.novaSenha(p.id).subscribe({
      next: (r) => {
        this.ocupado.set(false);
        this.conviteEnviado.set(null);
        this.mostrar({ nome: p.nome, login: p.login, senha: r.senha_temporaria, nova: true });
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        this.erro.set(erroDaEquipe(e, 'Não foi possível gerar a senha. Tente de novo.'));
      },
    });
  }

  private agir(chamada: Observable<unknown>, oQue: string): void {
    this.ocupado.set(true);
    this.erro.set(null);
    chamada.subscribe({
      next: () => this.ocupado.set(false),
      error: (e: unknown) => {
        this.ocupado.set(false);
        // A lista volta ao que o servidor tem (o select e o estado podem ter mudado na tela)
        this.equipe.carregar();
        this.erro.set(erroDaEquipe(e, `Não foi possível ${oQue}. Tente de novo.`));
      },
    });
  }

  private mostrar(s: SenhaMostrada): void {
    this.copiada.set(false);
    this.erroCopia.set(false);
    this.senhaMostrada.set(s);
  }

  protected dispensarSenha(): void {
    this.senhaMostrada.set(null);
    this.copiada.set(false);
    this.erroCopia.set(false);
  }

  protected copiar(s: SenhaMostrada): void {
    this.erroCopia.set(false);
    const clipboard = typeof navigator === 'undefined' ? undefined : navigator.clipboard;
    if (!clipboard) {
      this.erroCopia.set(true);
      return;
    }
    clipboard.writeText(s.senha).then(
      () => this.copiada.set(true),
      () => this.erroCopia.set(true),
    );
  }
}
