import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { LIMITES_SENHA } from '../core/api';
import { AuthService } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { ContaService } from '../conta/conta.service';
import { mensagemErro } from '../shared/erro';
import { DadosCadastraisBlocos } from './dados-cadastrais-blocos';
import { DadosCadastraisService } from './dados-cadastrais.service';
import { IdentidadeDoClienteCard } from './identidade-do-cliente';
import { PainelDoClienteService } from './painel-do-cliente.service';

// Minha conta (spec P, D4; W1; P1): quem sou, a troca do próprio nome, a troca da própria senha e os documentos que a clínica aceitou. O "Sair" e o contato do suporte ficam no menu. Com a senha provisória (trocar_senha) é a única tela que abre,
// dentro do painel do cliente; depois da troca, cai no Início.
interface DocumentoAceito {
  documento: string;
  versao: string;
  titulo: string;
  data: string;
}

function dataDoAceite(iso: string): string {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleDateString('pt-BR');
}

@Component({
  selector: 'app-conta-do-cliente',
  imports: [DadosCadastraisBlocos, IdentidadeDoClienteCard, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./cliente.css', './conta.page.css'],
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Minha conta</h1>
    <section class="cliente-secao" aria-labelledby="secao-dados" data-secao="dados">
      <h2 class="cliente-secao__titulo" id="secao-dados">Seus dados</h2>
      <div class="otz-card" data-quem>
        @if (painel.painel()?.ver_como) {
          <!-- Spec U5 lote 3, U8: no "ver como" o /api/eu é o da equipe ("Administrador"); aqui vai quem o cliente vê, o responsável dos dados cadastrais -->
          <h3 class="otz-secao__titulo" data-responsavel-nome>{{ responsavelNome() }}</h3>
          @if (responsavelEmail(); as email) {
            <p class="otz-kpi__referencia" data-responsavel-email>E-mail: {{ email }}</p>
          }
        } @else {
          <h3 class="otz-secao__titulo">{{ euService.eu()?.nome }}</h3>
          @if (euService.eu()?.login; as login) {
            <p class="otz-kpi__referencia">E-mail de acesso: {{ login }}</p>
          }
        }
        @if (!painel.painel()?.ver_como && !euService.trocarSenha()) {
          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); salvarNome()" data-nome>
            @if (erroDoNome()) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="nome">
                <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erroDoNome() }}</span>
              </div>
            }
            @if (nomeSalvo()) {
              <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-ok-nome>
                <i class="pi pi-check-circle" aria-hidden="true"></i><span>Nome salvo.</span>
              </div>
            }
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="conta-nome">Seu nome</label>
              <input
                class="otz-campo__controle"
                id="conta-nome"
                type="text"
                autocomplete="name"
                [value]="nomeNoCampo()"
                (input)="nomeEditado.set(valorDe($event)); nomeSalvo.set(false)"
              />
            </div>
            @if (nomeLongo()) {
              <p class="otz-campo__erro" data-erro-nome-longo>
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>O nome pode ter no máximo {{ limiteDoNome }} caracteres.</span>
              </p>
            }
            <div class="otz-secao__acoes">
              <button
                type="submit"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-salvar-nome
                [disabled]="!podeSalvarNome() || salvandoNome()"
              >
                {{ salvandoNome() ? 'Salvando…' : 'Salvar o nome' }}
              </button>
            </div>
          </form>
        }
        @if (!painel.painel()?.ver_como && !formularioDaSenha()) {
          <div class="otz-secao__acoes">
            <button
              type="button"
              class="otz-botao otz-botao--secundario cliente-alvo"
              data-abrir-senha
              (click)="senhaAberta.set(true)"
            >
              Trocar senha
            </button>
          </div>
        }
      </div>

    @if (!painel.painel()?.ver_como && formularioDaSenha()) {
      <section class="otz-card" aria-labelledby="conta-senha" data-cartao-senha>
        <h3 class="otz-secao__titulo" id="conta-senha">Trocar a senha</h3>
        @if (euService.trocarSenha()) {
          <div class="otz-mensagem otz-mensagem--info" role="status" data-aviso="provisoria">
            <i class="pi pi-info-circle" aria-hidden="true"></i>
            <span>Você entrou com uma senha provisória. Crie a sua para continuar.</span>
          </div>
        }
        <form class="otz-grade" novalidate (submit)="$event.preventDefault(); trocar()" data-senha>
          @if (erro()) {
            <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="senha">
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
            </div>
          }
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="conta-atual">Senha atual</label>
            <div class="cliente-senha-campo">
              <input
                class="otz-campo__controle"
                id="conta-atual"
                [type]="mostrar().atual ? 'text' : 'password'"
                autocomplete="current-password"
                [value]="atual()"
                (input)="atual.set(valorDe($event))"
              />
              <button
                type="button"
                class="otz-botao otz-botao--icone"
                [attr.aria-label]="mostrar().atual ? 'Esconder a senha atual' : 'Mostrar a senha atual'"
                [attr.aria-pressed]="mostrar().atual"
                data-mostrar="atual"
                (click)="alternar('atual')"
              >
                <i class="pi" [class]="mostrar().atual ? 'pi-eye-slash' : 'pi-eye'" aria-hidden="true"></i>
              </button>
            </div>
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="novaCurta()">
            <label class="otz-campo__rotulo" for="conta-nova">Senha nova</label>
            <div class="cliente-senha-campo">
              <input
                class="otz-campo__controle"
                id="conta-nova"
                [type]="mostrar().nova ? 'text' : 'password'"
                autocomplete="new-password"
                [maxLength]="limites.maximo"
                [attr.aria-invalid]="novaCurta() ? 'true' : null"
                [value]="nova()"
                (input)="nova.set(valorDe($event))"
                (blur)="novaTocada.set(true)"
              />
              <button
                type="button"
                class="otz-botao otz-botao--icone"
                [attr.aria-label]="mostrar().nova ? 'Esconder a senha nova' : 'Mostrar a senha nova'"
                [attr.aria-pressed]="mostrar().nova"
                data-mostrar="nova"
                (click)="alternar('nova')"
              >
                <i class="pi" [class]="mostrar().nova ? 'pi-eye-slash' : 'pi-eye'" aria-hidden="true"></i>
              </button>
            </div>
            @if (novaCurta()) {
              <p class="otz-campo__erro" data-erro-tamanho>
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>A senha nova precisa ter pelo menos {{ limites.minimo }} caracteres.</span>
              </p>
            } @else {
              <p class="otz-kpi__referencia">Pelo menos {{ limites.minimo }} caracteres.</p>
            }
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="naoConfere()">
            <label class="otz-campo__rotulo" for="conta-confirmacao">Repita a senha nova</label>
            <div class="cliente-senha-campo">
              <input
                class="otz-campo__controle"
                id="conta-confirmacao"
                [type]="mostrar().confirmacao ? 'text' : 'password'"
                autocomplete="new-password"
                [maxLength]="limites.maximo"
                [value]="confirmacao()"
                (input)="confirmacao.set(valorDe($event))"
              />
              <button
                type="button"
                class="otz-botao otz-botao--icone"
                [attr.aria-label]="
                  mostrar().confirmacao ? 'Esconder a repetição da senha' : 'Mostrar a repetição da senha'
                "
                [attr.aria-pressed]="mostrar().confirmacao"
                data-mostrar="confirmacao"
                (click)="alternar('confirmacao')"
              >
                <i class="pi" [class]="mostrar().confirmacao ? 'pi-eye-slash' : 'pi-eye'" aria-hidden="true"></i>
              </button>
            </div>
            @if (naoConfere()) {
              <p class="otz-campo__erro">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>As duas senhas novas não são iguais.</span>
              </p>
            }
          </div>
          <div class="otz-secao__acoes">
            <button
              type="submit"
              class="otz-botao cliente-alvo"
              [disabled]="!podeEnviar() || enviando()"
              data-trocar
            >
              {{ enviando() ? 'Trocando…' : 'Salvar a senha nova' }}
            </button>
            @if (!euService.trocarSenha()) {
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-fechar-senha
                (click)="fecharSenha()"
              >
                Cancelar
              </button>
            }
          </div>
        </form>
      </section>
    }
    </section>

    @if (!euService.trocarSenha()) {
      <app-dados-cadastrais-blocos />
    }

    @if (painel.painel()?.responsavel && !euService.trocarSenha()) {
      <section class="cliente-secao" aria-labelledby="secao-clinica" data-secao="clinica">
        <h2 class="cliente-secao__titulo" id="secao-clinica">Seu negócio no painel</h2>
        <app-identidade-do-cliente />
      </section>
    }

    @if (!euService.trocarSenha()) {
    <section class="cliente-secao" aria-labelledby="secao-documentos" data-secao="documentos">
      <h2 class="cliente-secao__titulo" id="secao-documentos">Documentos</h2>
      <div data-documentos>
      @if (documentosFalhou()) {
        <p class="otz-kpi__referencia" data-documentos-indisponiveis>
          Não foi possível ler os documentos agora. Tente de novo em instantes.
        </p>
      } @else if (documentos(); as lista) {
        @if (lista.length) {
          <!-- Q3, M8 e N10: uma linha por documento (nome, versão e data, "Ler"), sem cartão dentro de cartão -->
          <ul class="conta-documentos">
            @for (d of lista; track d.documento + d.versao) {
              <li class="conta-documento" data-documento [attr.data-documento-id]="d.documento">
                <span class="conta-documento__texto">
                  <span class="conta-documento__nome">{{ d.titulo }}</span>
                  <span class="otz-kpi__referencia" data-documento-detalhe>
                    Versão {{ d.versao }} · {{ d.data }}
                  </span>
                </span>
                <!-- Spec Z, N1: a leitura é a tela pública dos termos (a versão aceita), não o markdown cru -->
                <a
                  class="cliente-link conta-documento__ler"
                  [routerLink]="['/termos', d.documento, d.versao]"
                  target="_blank"
                  rel="noopener"
                  data-ler
                  [attr.aria-label]="'Ler ' + d.titulo"
                  >Ler</a
                >
              </li>
            }
          </ul>
        } @else {
          <p data-sem-documentos>Nenhum documento aceito ainda.</p>
        }
      } @else {
        <p class="otz-kpi__referencia" data-documentos-carregando>Carregando…</p>
      }
      </div>
    </section>
    }
  `,
})
export class ContaPage {
  protected readonly auth = inject(AuthService);
  protected readonly euService = inject(EuService);
  protected readonly painel = inject(PainelDoClienteService);
  private readonly router = inject(Router);
  private readonly contaService = inject(ContaService);

  // Spec P1: o limite é o do cadastro de usuário (o servidor confere de novo: 422)
  protected readonly limiteDoNome = 100;
  protected readonly nomeEditado = signal<string | null>(null);
  protected readonly salvandoNome = signal(false);
  protected readonly nomeSalvo = signal(false);
  protected readonly erroDoNome = signal<string | null>(null);
  private readonly dadosCadastrais = inject(DadosCadastraisService);
  // Spec U5 lote 3, U8: o responsável da conta, lido dos dados cadastrais (o que o cliente vê no lugar do membro da equipe)
  protected readonly responsavelNome = computed(
    () => this.dadosCadastrais.visao()?.dados.responsavel_nome?.trim() || 'Responsável ainda não informado',
  );
  protected readonly responsavelEmail = computed(() => this.dadosCadastrais.visao()?.dados.responsavel_email?.trim() || '');
  protected readonly nomeNoCampo = computed(() => this.nomeEditado() ?? this.euService.eu()?.nome ?? '');
  // O servidor conta pontos de código, não unidades UTF-16 (um emoji vale 1): por isso não há maxLength rígido no campo
  protected readonly nomeLongo = computed(() => [...this.nomeNoCampo().trim()].length > this.limiteDoNome);
  protected readonly podeSalvarNome = computed(() => {
    const aparado = this.nomeNoCampo().trim();
    return aparado.length > 0 && !this.nomeLongo() && aparado !== (this.euService.eu()?.nome ?? '');
  });

  protected readonly limites = LIMITES_SENHA;
  protected readonly atual = signal('');
  protected readonly nova = signal('');
  protected readonly confirmacao = signal('');
  protected readonly enviando = signal(false);
  // W3: os campos da senha só aparecem depois de "Trocar senha" (com a senha provisória, já abertos)
  protected readonly senhaAberta = signal(false);
  protected readonly formularioDaSenha = computed(
    () => this.senhaAberta() || this.euService.trocarSenha(),
  );
  protected readonly erro = signal<string | null>(null);

  // D10: o erro de tamanho aparece ao sair do campo, não só a dica
  protected readonly novaTocada = signal(false);
  protected readonly mostrar = signal({ atual: false, nova: false, confirmacao: false });
  protected readonly novaCurta = computed(
    () => this.novaTocada() && this.nova().length > 0 && this.nova().length < LIMITES_SENHA.minimo,
  );

  // D6: os documentos aceitos (título, versão, data, de onde veio o aceite) e a leitura do texto
  protected readonly documentos = signal<DocumentoAceito[] | null>(null);
  protected readonly documentosFalhou = signal(false);

  protected readonly naoConfere = computed(
    () => !!this.confirmacao() && this.confirmacao() !== this.nova(),
  );
  protected readonly podeEnviar = computed(
    () =>
      !!this.atual() &&
      this.nova().length >= LIMITES_SENHA.minimo &&
      this.nova() === this.confirmacao(),
  );

  constructor() {
    // Com a senha provisória o servidor recusa os aceites (403 trocar_senha): nem pede, e a seção não aparece
    if (this.euService.trocarSenha()) return;
    forkJoin({ termos: this.contaService.termos(), aceites: this.contaService.aceites() }).subscribe({
      next: ({ termos, aceites }) =>
        this.documentos.set(
          aceites.map((a) => ({
            documento: a.documento,
            versao: a.versao,
            titulo: termos.find((t) => t.documento === a.documento)?.titulo ?? a.documento,
            data: dataDoAceite(a.aceito_em),
          })),
        ),
      error: () => this.documentosFalhou.set(true),
    });
  }

  protected salvarNome(): void {
    if (!this.podeSalvarNome() || this.salvandoNome()) return;
    this.salvandoNome.set(true);
    this.erroDoNome.set(null);
    this.nomeSalvo.set(false);
    this.contaService.trocarNome(this.nomeNoCampo().trim()).subscribe({
      next: ({ nome }) => {
        this.salvandoNome.set(false);
        this.euService.eu.update((eu) => (eu ? { ...eu, nome } : eu));
        this.nomeEditado.set(null);
        this.nomeSalvo.set(true);
      },
      error: (e: unknown) => {
        this.salvandoNome.set(false);
        this.erroDoNome.set(mensagemErro(e, 'Não foi possível salvar o nome. Tente de novo.'));
      },
    });
  }

  protected fecharSenha(): void {
    this.senhaAberta.set(false);
    this.atual.set('');
    this.nova.set('');
    this.confirmacao.set('');
    this.novaTocada.set(false);
    this.erro.set(null);
  }

  protected alternar(campo: 'atual' | 'nova' | 'confirmacao'): void {
    this.mostrar.update((m) => ({ ...m, [campo]: !m[campo] }));
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected trocar(): void {
    if (!this.podeEnviar() || this.enviando()) return;
    this.enviando.set(true);
    this.erro.set(null);
    this.auth.trocarSenha(this.atual(), this.nova()).subscribe({
      next: () => {
        this.enviando.set(false);
        this.atual.set('');
        this.nova.set('');
        this.confirmacao.set('');
        // Com a senha nova, o guard espera o /api/eu novo e leva ao Início do cliente
        void this.router.navigateByUrl('/cliente');
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível trocar a senha. Tente de novo.'));
      },
    });
  }
}
