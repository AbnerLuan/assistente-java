import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { mensagemErro } from '../shared/erro';
import { IdentidadeService, LOGO_MAXIMO_BYTES, TIPOS_DE_LOGO } from './identidade.service';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { OPCOES_DE_TEMA, TEMA_PADRAO, TemaDoPainel, TemaService, temaValido } from './tema.service';

const ACEITOS = TIPOS_DE_LOGO.join(',');
const MAXIMO_DO_NOME = 60;

function paraBase64(bytes: Uint8Array): string {
  let texto = '';
  for (let i = 0; i < bytes.length; i += 0x8000) {
    texto += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  }
  return btoa(texto);
}

// O que o servidor respondeu ao logo, na língua da dona da clínica (413 grande, 415 tipo, 422 dimensões ou campo).
export function erroDoLogo(e: unknown): string {
  const status = e instanceof HttpErrorResponse ? e.status : 0;
  if (status === 413) return 'O logo é grande demais. Use uma imagem de até 256 KB.';
  if (status === 415) return 'Use uma imagem PNG, JPEG ou WebP.';
  if (status === 403) return 'Só o responsável pela conta troca o logo e o nome.';
  if (status === 422) {
    const detalhe = JSON.stringify((e as HttpErrorResponse).error ?? '');
    if (/dimensions/i.test(detalhe)) return 'A imagem deve ter no máximo 1024 x 1024 pixels.';
    if (/control characters/i.test(detalhe)) return 'O nome não pode ter caracteres de controle.';
    if (/at most/i.test(detalhe)) return `O nome pode ter até ${MAXIMO_DO_NOME} caracteres.`;
    return 'Não foi possível usar esse logo ou nome. Confira e tente de novo.';
  }
  return mensagemErro(e, 'Não foi possível salvar. Tente de novo.');
}

// O que o servidor respondeu à troca de cores (403 só o responsável, 422 valor fora das três paletas).
export function erroDoTema(e: unknown): string {
  const status = e instanceof HttpErrorResponse ? e.status : 0;
  if (status === 403) return 'Só o responsável pela conta troca as cores do painel.';
  if (status === 422) return 'Escolha uma das três opções de cores.';
  return mensagemErro(e, 'Não foi possível salvar as cores. Tente de novo.');
}

// Logo e nome da clínica (spec P, P3, D15). Todo usuário vê; só o responsável troca. O arquivo é conferido aqui só por gentileza (tipo e tamanho): o servidor confere de novo pelos bytes.
@Component({
  selector: 'app-identidade-do-cliente',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./cliente.css', './cores-do-painel.css'],
  styles: `
    .identidade-logo { display: flex; flex-direction: column; gap: var(--otz-space-xs); align-items: flex-start; }
    .identidade-logo__acoes { display: flex; flex-wrap: wrap; gap: var(--otz-space-xs); align-self: stretch; }
    [data-salvo] { min-height: 1.5rem; margin: 0; }
  `,
  template: `
    <section class="otz-card" aria-labelledby="logo-titulo" data-identidade>
      <h3 class="otz-secao__titulo" id="logo-titulo">Logo</h3>
      @if (erroLogo()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="identidade">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erroLogo() }}</span>
        </div>
      }
      @if (logoSalvo()) {
        <div class="otz-mensagem otz-mensagem--info" role="status" data-salvo-logo>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ logoSalvo() }}</span>
        </div>
      }
      <div class="identidade-logo">
        @if (logoVisto(); as url) {
          <img class="cliente-logo-previa" [src]="url" alt="Logo da clínica" data-logo-previa />
        } @else {
          <p class="otz-kpi__referencia" data-sem-logo>Ainda sem logo.</p>
        }
        @if (podeEditar()) {
          <!-- Q3, M9: o campo de arquivo do navegador fica escondido; o botão abre a escolha e o logo é enviado ao escolher -->
          <input
            #arquivo
            hidden
            type="file"
            id="identidade-logo"
            [accept]="aceitos"
            (change)="escolher($event)"
            data-arquivo
          />
          <div class="identidade-logo__acoes" data-form-logo>
            <button
              type="button"
              class="otz-botao otz-botao--secundario cliente-alvo"
              [disabled]="salvandoLogo()"
              (click)="arquivo.click()"
              data-escolher-logo
            >
              {{ salvandoLogo() ? 'Enviando…' : temLogoNaTela() ? 'Trocar' : 'Escolher logo' }}
            </button>
            @if (temLogoNaTela()) {
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                [disabled]="salvandoLogo()"
                (click)="removerLogo()"
                data-remover-logo
              >
                Remover
              </button>
            }
          </div>
          <p class="otz-kpi__referencia">PNG, JPEG ou WebP, até 256 KB.</p>
        } @else {
          <p class="otz-kpi__referencia" data-so-leitura>
            Só o responsável pela conta troca o logo e o nome.
          </p>
        }
      </div>
    </section>
    @if (podeEditar()) {
      <section class="otz-card" aria-labelledby="nome-titulo" data-nome-da-clinica>
        <h3 class="otz-secao__titulo" id="nome-titulo">Nome no topo</h3>
        <form
          class="otz-grade"
          novalidate
          (submit)="$event.preventDefault(); salvar()"
          data-form-identidade
        >
          @if (erro()) {
            <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="nome">
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
            </div>
          }
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="identidade-nome">Nome que aparece no topo</label>
            <input
              class="otz-campo__controle"
              id="identidade-nome"
              type="text"
              autocomplete="off"
              [maxLength]="maximoDoNome"
              [placeholder]="painel.painel()?.cliente?.nome ?? ''"
              [value]="nome()"
              (input)="nome.set(valorDe($event)); salvo.set(false)"
              (blur)="salvar()"
            />
            <!-- Q3, M10: salva ao sair do campo; o aviso fica no lugar, sem empurrar a tela -->
            <p class="otz-kpi__referencia" role="status" data-salvo>
              @if (salvando()) {
                Salvando…
              } @else if (salvo()) {
                <i class="pi pi-check" aria-hidden="true"></i> Salvo
              }
            </p>
          </div>
        </form>
      </section>
    }
    <section class="otz-card" aria-labelledby="cores-titulo" data-cores>
      <h3 class="otz-secao__titulo" id="cores-titulo">Cores do painel</h3>
      <div class="otz-grade" data-form-cores>
        @if (erroDoTema()) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="cores">
            <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erroDoTema() }}</span>
          </div>
        }
        @if (temaSalvo()) {
          <div class="otz-mensagem otz-mensagem--info" role="status" data-salvo-cores>
            <i class="pi pi-check-circle" aria-hidden="true"></i><span>Cores salvas.</span>
          </div>
        }
        <fieldset class="cliente-cores" aria-describedby="cores-ajuda" data-grupo-cores>
          <legend class="otz-campo__rotulo">Escolha as cores do painel</legend>
          @for (opcao of opcoes; track opcao.id) {
            <label
              class="cliente-cor"
              [class.cliente-cor--escolhida]="temaEscolhido() === opcao.id"
            >
              <input
                class="cliente-cor__radio"
                type="radio"
                name="tema-do-painel"
                [value]="opcao.id"
                [checked]="temaEscolhido() === opcao.id"
                [disabled]="!podeEditar() || salvandoTema()"
                (change)="escolherTema(opcao.id)"
                [attr.data-tema-opcao]="opcao.id"
              />
              <span class="cliente-previa" [attr.data-tema-previa]="opcao.id" aria-hidden="true">
                <span class="cliente-previa__texto">Aa</span>
                <span class="cliente-previa__acao"></span>
              </span>
              <span class="cliente-cor__nome">{{ opcao.rotulo }}</span>
              <span class="otz-kpi__referencia">{{ opcao.descricao }}</span>
            </label>
          }
        </fieldset>
        @if (podeEditar()) {
          <p class="otz-kpi__referencia" id="cores-ajuda">
            A escolha vale para todas as pessoas da sua clínica e é salva na hora.
          </p>
        } @else {
          <p class="otz-kpi__referencia" id="cores-ajuda" data-so-leitura-cores>
            Só o responsável pela conta troca as cores do painel.
          </p>
        }
      </div>
    </section>
  `,
})
export class IdentidadeDoClienteCard {
  private readonly identidade = inject(IdentidadeService);
  protected readonly painel = inject(PainelDoClienteService);

  protected readonly aceitos = ACEITOS;
  protected readonly maximoDoNome = MAXIMO_DO_NOME;
  protected readonly nome = signal(this.painel.painel()?.cliente?.nome_exibicao ?? '');
  // O que o servidor tem hoje: ao sair do campo, só grava se mudou
  private nomeGravado = (this.painel.painel()?.cliente?.nome_exibicao ?? '').trim();
  // undefined = mantém; null = tira; texto = troca
  private readonly logoNovo = signal<string | null | undefined>(undefined);
  private readonly previaNova = signal<string | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly salvo = signal(false);
  protected readonly salvando = signal(false);
  // W3: o logo tem envio próprio (miniatura, enviar, remover); o nome, o seu
  protected readonly erroLogo = signal<string | null>(null);
  protected readonly logoSalvo = signal<string | null>(null);
  protected readonly salvandoLogo = signal(false);

  private readonly temaDoPainel = inject(TemaService);
  protected readonly opcoes = OPCOES_DE_TEMA;
  // null = ainda não mexeu: vale o tema que está na tela
  private readonly temaMarcado = signal<TemaDoPainel | null>(null);
  protected readonly temaEscolhido = computed(
    () => this.temaMarcado() ?? this.temaDoPainel.tema() ?? TEMA_PADRAO,
  );
  protected readonly erroDoTema = signal<string | null>(null);
  protected readonly temaSalvo = signal(false);
  protected readonly salvandoTema = signal(false);
  private relogioDoAviso: ReturnType<typeof setTimeout> | undefined;

  protected readonly podeEditar = computed(() => !!this.painel.painel()?.responsavel);
  protected readonly logoVisto = computed(() =>
    this.logoNovo() === null ? null : (this.previaNova() ?? this.identidade.logoUrl()),
  );
  protected readonly temLogoNaTela = computed(() => !!this.logoVisto());

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.relogioDoAviso);
      this.trocarPrevia(null);
    });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  // Q3, M9: escolher o arquivo já o envia (sem o segundo botão "Enviar o logo")
  protected async escolher(evento: Event): Promise<void> {
    const entrada = evento.target as HTMLInputElement;
    const arquivo = entrada.files?.[0];
    this.erroLogo.set(null);
    this.logoSalvo.set(null);
    if (!arquivo) return;
    if (!(TIPOS_DE_LOGO as readonly string[]).includes(arquivo.type)) {
      entrada.value = '';
      this.erroLogo.set('Use uma imagem PNG, JPEG ou WebP.');
      return;
    }
    if (arquivo.size > LOGO_MAXIMO_BYTES) {
      entrada.value = '';
      this.erroLogo.set('O logo é grande demais. Use uma imagem de até 256 KB.');
      return;
    }
    const bytes = new Uint8Array(await arquivo.arrayBuffer());
    this.logoNovo.set(paraBase64(bytes));
    this.trocarPrevia(URL.createObjectURL(arquivo));
    entrada.value = '';
    this.salvarLogo();
  }

  // W1, D1: escolher a paleta aplica e grava na hora (não há botão de salvar). Clicar na que já vale não faz nada.
  protected escolherTema(tema: TemaDoPainel): void {
    if (this.salvandoTema() || !this.podeEditar()) return;
    if (tema === (this.temaDoPainel.tema() ?? TEMA_PADRAO)) return;
    this.temaMarcado.set(tema);
    this.salvarTema();
  }

  // Só o tema vai no corpo (nome e logo ficam como estão). Aplica na hora com o que o servidor devolveu.
  protected salvarTema(): void {
    if (this.salvandoTema() || !this.podeEditar()) return;
    this.salvandoTema.set(true);
    this.erroDoTema.set(null);
    this.temaSalvo.set(false);
    this.identidade.gravar({ tema: this.temaEscolhido() }).subscribe({
      next: (resposta) => {
        this.salvandoTema.set(false);
        this.temaSalvo.set(true);
        clearTimeout(this.relogioDoAviso);
        this.relogioDoAviso = setTimeout(() => this.temaSalvo.set(false), 3000);
        this.temaDoPainel.aplicarSeAtivo(
          temaValido(resposta?.tema) ? resposta.tema : this.temaEscolhido(),
        );
        this.temaMarcado.set(null);
      },
      error: (e: unknown) => {
        this.salvandoTema.set(false);
        this.temaMarcado.set(null);
        this.erroDoTema.set(erroDoTema(e));
      },
    });
  }

  // Tira o logo na hora (sem outro clique): o corpo leva só logo_base64 nulo
  protected removerLogo(): void {
    if (this.salvandoLogo()) return;
    this.logoNovo.set(null);
    this.trocarPrevia(null);
    this.gravarLogo(null, 'Logo removido.');
  }

  // Envia só o logo escolhido (o nome não vai junto)
  protected salvarLogo(): void {
    const logo = this.logoNovo();
    if (this.salvandoLogo() || !logo) return;
    this.gravarLogo(logo, 'Logo salvo.');
  }

  private gravarLogo(logo: string | null, aviso: string): void {
    this.salvandoLogo.set(true);
    this.erroLogo.set(null);
    this.logoSalvo.set(null);
    this.identidade.gravar({ logo_base64: logo }).subscribe({
      next: () => {
        this.salvandoLogo.set(false);
        this.logoSalvo.set(aviso);
        if (logo) {
          this.logoNovo.set(undefined);
          this.trocarPrevia(null);
        }
      },
      error: (e: unknown) => {
        this.salvandoLogo.set(false);
        // Falhou: volta ao logo que o servidor tem (sem a prévia do arquivo que não subiu)
        this.logoNovo.set(undefined);
        this.trocarPrevia(null);
        this.erroLogo.set(erroDoLogo(e));
      },
    });
  }

  // A prévia é um endereço local: solta o anterior ao trocar
  private trocarPrevia(url: string | null): void {
    const antiga = this.previaNova();
    if (antiga) URL.revokeObjectURL(antiga);
    this.previaNova.set(url);
  }

  // Só o nome vai no corpo (o logo tem o envio dele)
  protected salvar(): void {
    const nome = this.nome().trim();
    // Q3, M10: ao sair do campo só grava se o nome mudou
    if (this.salvando() || nome === this.nomeGravado) return;
    this.salvando.set(true);
    this.erro.set(null);
    this.salvo.set(false);
    this.identidade.gravar({ nome_exibicao: nome || null }).subscribe({
      next: () => {
        this.salvando.set(false);
        this.nomeGravado = nome;
        // Editou durante o envio: o valor novo ainda não foi gravado, então grava de novo e não diz "Salvo" para o antigo
        if (this.nome().trim() !== nome) {
          this.salvar();
          return;
        }
        this.salvo.set(true);
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.erro.set(erroDoLogo(e));
      },
    });
  }
}
