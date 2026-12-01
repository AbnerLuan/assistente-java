import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ComAlteracoesPendentes } from '../shared/alteracoes-pendentes.guard';
import { NumerosService } from '../numeros/numeros.service';
import { mensagemErro } from '../shared/erro';
import {
  AtendimentoDoCliente,
  ComoResponde,
  ConfigurarService,
  DIAS_DA_SEMANA,
  DiaDaSemana,
  FUSOS_DO_BRASIL,
  FaixaDeHorario,
  GravacaoDoAtendimento,
  HorarioDoCliente,
} from './configurar.service';
import {
  LIMITE_DA_SECAO,
  SECOES_DA_BASE,
  SecaoDaBase,
  TextosDaBase,
  comporBase,
  lerBase,
  preenchida,
} from './base-da-ia';
import { iaPorConfigurar } from './depois-de-conectar';
import { CresceComOTexto } from './cresce-com-o-texto';
import { LembrarDosContatos } from './lembrar-dos-contatos';
import { NumerosIgnorados } from './numeros-ignorados';
import { SeletorDeNumero } from './seletor-de-numero';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { ROTULO_DO_COMO_RESPONDE } from './rotulos-do-cliente';

const ROTULO_DO_DIA: Record<DiaDaSemana, string> = {
  seg: 'Segunda',
  ter: 'Terça',
  qua: 'Quarta',
  qui: 'Quinta',
  sex: 'Sexta',
  sab: 'Sábado',
  dom: 'Domingo',
};

const MODOS_ESCOLHIDOS: ComoResponde[] = [
  'ia_primeiro',
  'humano_primeiro',
  'so_fora_do_horario',
  'desligado',
];
const LIMITE_INSTRUCOES = 4000;
const LIMITE_MENSAGEM = 500;

// Spec G2: as etapas fixas, na ordem da tela. O nome vai em ?etapa=; o número (?passo=) continua valendo.
export type Etapa = 'como' | 'sabe' | 'horario' | 'mensagens' | 'ignorados';
export const ETAPAS: { nome: Etapa; rotulo: string }[] = [
  { nome: 'como', rotulo: 'Como responde' },
  { nome: 'sabe', rotulo: 'O que a IA sabe' },
  { nome: 'horario', rotulo: 'Horário' },
  { nome: 'mensagens', rotulo: 'Mensagens' },
  // Spec G3: a lista de contatos que a IA não responde; guarda sozinha (sem Salvar da etapa) e só abre fora do modo guiado
  { nome: 'ignorados', rotulo: 'Números ignorados' },
];
const FUSO_PADRAO = 'America/Sao_Paulo';
// Marca na fotografia do "salvo" quando a base da tela é sugestão do cadastro: nunca igual ao que a tela tem
const SUGERIDA_NAO_SALVA = 'sugerida-nao-salva';

// Duas faixas por dia bastam para manhã e tarde; o que vier a mais do servidor é preservado na gravação
interface DiaEditavel {
  dia: DiaDaSemana;
  aberto: boolean;
  faixas: FaixaDeHorario[];
}

// "08:00–12:00 e 13:30–18:00" ou "fechado"
export function resumoDoDia(faixas: FaixaDeHorario[]): string {
  const validas = faixas.filter(([a, b]) => a && b);
  return validas.length ? validas.map(([a, b]) => `${a}–${b}`).join(' e ') : 'fechado';
}

// A frase da prévia do horário: o que a IA faz dentro e fora dele, pelo "como responde" escolhido
export function fraseDoHorario(como: string): string {
  if (como === 'desligado') return 'A IA está pausada: não responde em nenhum horário.';
  if (como === 'so_fora_do_horario')
    return 'Nestes horários a equipe atende; fora deles a IA responde.';
  if (como === 'humano_primeiro')
    return 'Nestes horários a equipe responde primeiro; a IA cobre a demora.';
  if (como === 'acompanhado') return 'A equipe do Deu Retorno acompanha o atendimento.';
  return 'A IA responde sempre; nestes horários a equipe também está disponível para assumir.';
}

// O 422 de IA sem provedor fala em "nuvem" e "endpoint": o dono do negócio lê "fale com a gente"
export function erroAmigavel(erro: unknown): string {
  const texto = mensagemErro(erro, 'Não foi possível salvar. Tente de novo.');
  return /n[ãa]o configurad/i.test(texto)
    ? 'A IA ainda não pode ser ligada neste número. Fale com a gente.'
    : texto;
}

// Configurar a IA (spec P, P2, D6): em passos curtos para o celular. Só os campos da D6; o resto da configuração é da equipe.
@Component({
  selector: 'app-configurar-do-cliente',
  imports: [RouterLink, NumerosIgnorados, LembrarDosContatos, SeletorDeNumero, CresceComOTexto],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(window:beforeunload)': 'avisarAoFecharAba($event)' },
  styleUrl: './cliente.css',
  styles: `
    /* Spec G2: as etapas da configuração. A faixa rola dentro dela; a página não ganha barra horizontal. */
    .cliente-abas {
      max-width: 100%;
    }

    .cliente-abas__aba {
      flex: none;
      min-height: var(--otz-control-height-lg);
      white-space: nowrap;
    }

    .cliente-troca {
      flex-wrap: wrap;
    }

    /* U5, lote 7 (U19a): a opção de "Como a IA responde" é um cartão inteiro clicável: o círculo e o título lado a lado, à esquerda, e a descrição embaixo */
    .configurar-opcao {
      cursor: pointer;
      border: var(--otz-border-width-thin) solid var(--otz-color-border-subtle);
    }

    .configurar-opcao__topo {
      flex-wrap: nowrap;
      justify-content: flex-start;
      gap: var(--otz-space-sm);
    }

    .configurar-opcao:hover {
      background-color: var(--otz-color-bg-hover);
    }

    .configurar-opcao:has(input:checked) {
      border-color: var(--otz-color-border-active);
      background-color: var(--otz-color-bg-selected);
    }

    .configurar-opcao:has(input:focus-visible) {
      outline-width: var(--otz-focus-width);
      outline-style: solid;
      outline-color: var(--otz-color-focus-ring);
      outline-offset: var(--otz-focus-offset);
    }

    /* Spec U5, U1: o Salvar/Continuar da etapa fica preso ao pé da área que rola (o <main> do casco). O main tem padding-bottom de --otz-iza-reserve e o sticky
       conta a partir da borda de dentro do padding: sem a compensação a barra parava 80 px acima do pé e o formulário passava por baixo dela. */
    .cliente-acoes--fixa {
      position: sticky;
      z-index: 1;
      bottom: calc(var(--otz-iza-reserve) * -1);
      min-height: var(--otz-control-height-lg);
      padding-block: var(--otz-space-sm);
      border-top: var(--otz-border-width-thin) solid var(--otz-color-border-subtle);
      background-color: var(--otz-color-bg-surface);
    }

    /* Celular: a barra de baixo do casco é fixa e o padding do main a reserva; a barra da etapa para logo acima dela, com os dois botões lado a lado */
    @media (max-width: 44.999rem) {
      .cliente-acoes--fixa {
        bottom: calc(var(--cliente-barra-altura) - var(--otz-iza-reserve));
        flex-wrap: nowrap;
      }

      .cliente-acoes--fixa > .otz-botao {
        flex: 1 1 0;
      }
    }

    /* Spec U5, U3: indicador de passos da primeira configuração. Não é aba: sem cursor de aba, sem papel de aba, e só os passos já feitos são botões. */
    .cliente-etapas {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-xs) var(--otz-space-md);
      margin: var(--otz-space-none);
      padding: var(--otz-space-xs) var(--otz-space-none);
      list-style: none;
    }

    .cliente-etapas__item {
      display: flex;
      align-items: center;
      gap: var(--otz-space-xs);
      min-height: var(--otz-control-height-lg);
      color: var(--otz-color-text-secondary);
      font: var(--otz-typography-dense);
    }

    .cliente-etapas__botao {
      display: inline-flex;
      align-items: center;
      gap: var(--otz-space-xs);
      min-height: var(--otz-control-height-lg);
      padding: var(--otz-space-none) var(--otz-space-2xs);
      border: none;
      background: transparent;
      color: var(--otz-color-text-link-strong);
      font: inherit;
      cursor: pointer;
    }

    .cliente-etapas__botao:hover .cliente-etapas__nome {
      text-decoration: underline;
    }

    .cliente-etapas__numero {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      flex: none;
      width: var(--otz-space-lg);
      height: var(--otz-space-lg);
      border-radius: 50%;
      border: var(--otz-border-width-thin) solid var(--otz-color-border-control);
      font: var(--otz-typography-label);
    }

    .cliente-etapas__item--feito .cliente-etapas__numero {
      border-color: var(--otz-color-text-link-strong);
      background-color: var(--otz-color-bg-selected);
    }

    .cliente-etapas__item--atual {
      color: var(--otz-color-text-default);
      font-weight: var(--otz-font-weight-bold);
    }

    .cliente-etapas__item--atual .cliente-etapas__numero {
      border-color: var(--otz-color-action-primary-bg);
      background-color: var(--otz-color-action-primary-bg);
      color: var(--otz-color-text-on-primary);
    }
  `,
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Configurar a IA</h1>

    @if (semNumero()) {
      <div class="otz-estado" data-sem-numero>
        <p class="otz-estado__titulo">Falta conectar o WhatsApp</p>
        <p class="otz-estado__texto">Depois disso você ajusta aqui como a IA responde.</p>
        @if (painel.temNoMenu('whatsapp')) {
          <a class="otz-botao cliente-alvo" routerLink="/cliente/whatsapp">Conectar WhatsApp</a>
        }
      </div>
    } @else if (erroDeCarga(); as mensagem) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="carga">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
      </div>
    } @else if (carregando()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    } @else {
      <app-seletor-de-numero
        [numeros]="listaDeNumeros()"
        [valor]="numeroId()"
        [desativado]="alteracoesPendentes() || copiando()"
        idDoCampo="configurar-numero"
        (escolher)="escolherNumero($event)"
      />
      @if (listaDeNumeros().length > 1 && alteracoesPendentes()) {
        <p class="otz-kpi__referencia" data-numero-bloqueado>
          Salve ou descarte as alterações para trocar de número.
        </p>
      }
      @if (outrosNumeros().length > 0 && !acompanhado()) {
        <div class="cliente-troca" data-copiar>
          @if (!confirmandoCopia()) {
            <button
              type="button"
              class="otz-botao otz-botao--secundario cliente-alvo"
              data-copiar-abrir
              [disabled]="alteracoesPendentes()"
              (click)="confirmandoCopia.set(true)"
            >
              Copiar a configuração de outro número
            </button>
          } @else {
            <label class="otz-campo">
              <span class="otz-campo__rotulo">Copiar de</span>
              <select
                class="otz-campo__controle"
                data-copiar-origem
                (change)="origemEscolhida.set(+$any($event.target).value)"
              >
                @for (n of outrosNumeros(); track n.id) {
                  <option [value]="n.id" [selected]="origemDaCopia() === n.id">{{ n.apelido }}</option>
                }
              </select>
            </label>
            <span class="otz-kpi__referencia">A configuração deste número será substituída pela do número escolhido.</span>
            <span class="cliente-acoes">
              <button
                type="button"
                class="otz-botao cliente-alvo"
                data-copiar-confirmar
                [disabled]="copiando()"
                (click)="copiar()"
              >
                {{ copiando() ? 'Copiando…' : 'Copiar' }}
              </button>
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-copiar-cancelar
                (click)="confirmandoCopia.set(false)"
              >
                Cancelar
              </button>
            </span>
          }
        </div>
      }
      @if (guiado()) {
        <ol class="cliente-etapas" aria-label="Passos da primeira configuração" data-passos>
          @for (e of abas(); track e.nome; let i = $index) {
            <li
              class="cliente-etapas__item"
              [class.cliente-etapas__item--feito]="i + 1 < passo()"
              [class.cliente-etapas__item--atual]="i + 1 === passo()"
              [attr.aria-current]="i + 1 === passo() ? 'step' : null"
              [attr.data-etapa]="e.nome"
              [attr.data-passo-atual]="i + 1 === passo() ? '' : null"
            >
              @if (i + 1 < passo()) {
                <button type="button" class="cliente-etapas__botao" (click)="irPara(i + 1)">
                  <span class="cliente-etapas__numero" aria-hidden="true">{{ i + 1 }}</span>
                  <span class="cliente-etapas__nome">{{ e.rotulo }}</span>
                  <span class="otz-sr-only">(feito)</span>
                </button>
              } @else {
                <span class="cliente-etapas__numero" aria-hidden="true">{{ i + 1 }}</span>
                <span class="cliente-etapas__nome">{{ e.rotulo }}</span>
                @if (i + 1 === passo()) {
                  <span class="otz-sr-only">(passo atual, {{ i + 1 }} de {{ total }})</span>
                }
              }
            </li>
          }
        </ol>
      } @else {
        <div class="otz-abas cliente-abas" role="tablist" aria-label="Etapas da configuração" data-abas>
          @for (e of abas(); track e.nome; let i = $index) {
            <button
              type="button"
              role="tab"
              class="otz-abas__aba cliente-abas__aba"
              [attr.data-etapa]="e.nome"
              [attr.aria-selected]="passo() === i + 1"
              (click)="irPara(i + 1)"
            >
              {{ e.rotulo }}
            </button>
          }
        </div>
      }

      @if (pendente() !== null) {
        <div
          class="otz-mensagem otz-mensagem--aviso cliente-troca"
          role="alertdialog"
          aria-label="Alterações não salvas"
          data-troca
        >
          <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
          <span>Você tem alterações não salvas nesta etapa.</span>
          <span class="cliente-acoes">
            <button
              type="button"
              class="otz-botao cliente-alvo"
              data-troca-salvar
              [disabled]="salvando()"
              (click)="trocarSalvando()"
            >
              Salvar
            </button>
            <button
              type="button"
              class="otz-botao otz-botao--secundario cliente-alvo"
              data-troca-descartar
              (click)="trocarDescartando()"
            >
              Descartar
            </button>
          </span>
        </div>
      }

      @if (salvo()) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ textoSalvo() }}</span>
        </div>
      }
      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="gravar">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
        </div>
      }

      <form class="otz-grade" novalidate (submit)="$event.preventDefault(); enviar()" data-form>
        @switch (passo()) {
          @case (1) {
            <section class="otz-card" aria-labelledby="cfg-como" data-passo="como">
              <h2 class="otz-secao__titulo" id="cfg-como">Como a IA responde</h2>
              @if (acompanhado()) {
                <p data-acompanhado>{{ rotulos['acompanhado'].texto }}</p>
              } @else {
                <div class="cliente-lista" role="radiogroup" aria-labelledby="cfg-como">
                  @for (m of modos; track m) {
                    <label class="cliente-linha configurar-opcao" [attr.data-modo]="m">
                      <span class="cliente-linha__topo configurar-opcao__topo">
                        <input
                          type="radio"
                          name="como_responde"
                          [value]="m"
                          [checked]="como() === m"
                          (change)="como.set(m)"
                        />
                        <span class="cliente-linha__nome">{{ rotulos[m].titulo }}</span>
                      </span>
                      <span class="cliente-linha__previa">{{ rotulos[m].texto }}</span>
                    </label>
                  }
                </div>
              }
              @if (numeroId(); as id) {
                <app-lembrar-dos-contatos [numeroId]="id" />
              }
            </section>
          }
          @case (2) {
            <section class="otz-card" aria-labelledby="cfg-sabe" data-passo="sabe">
              <h2 class="otz-secao__titulo" id="cfg-sabe">O que a IA sabe</h2>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cfg-instrucoes">Instruções para a IA</label>
                <textarea
                  class="otz-campo__controle cliente-cresce"
                  appCresceComOTexto
                  id="cfg-instrucoes"
                  rows="6"
                  [maxLength]="limiteInstrucoes"
                  [value]="instrucoes()"
                  (input)="instrucoes.set(valorDe($event))"
                ></textarea>
                <p class="otz-kpi__referencia">
                  Como ela deve falar e o que nunca deve fazer. {{ instrucoes().length }}/{{
                    limiteInstrucoes
                  }}
                </p>
              </div>
              <h3 class="otz-secao__titulo" data-base-titulo>Sobre o seu negócio</h3>
              <p class="otz-kpi__referencia">
                O que a IA sabe do seu negócio. Escreva do seu jeito, o exemplo em cinza é só uma
                dica.
              </p>
              @if (sugerida()) {
                <div class="otz-mensagem otz-mensagem--aviso" role="status" data-base-sugerida>
                  <i class="pi pi-info-circle" aria-hidden="true"></i
                  ><span
                    >Confira e salve: a IA só responde depois de salvar. Colocamos aqui o que você
                    contou no cadastro.</span
                  >
                </div>
              }
              @if (servidorSemServicos()) {
                <div class="otz-mensagem otz-mensagem--aviso" role="status" data-sem-servicos>
                  <i class="pi pi-exclamation-triangle" aria-hidden="true"></i
                  ><span
                    >Sem "Serviços e preços" salvos a IA não responde. Preencha esta seção e
                    salve.</span
                  >
                </div>
              }
              @for (s of secoes; track s.id) {
                <div class="otz-campo" [attr.data-secao]="s.id">
                  <label class="otz-campo__rotulo" [for]="'cfg-secao-' + s.id">{{
                    s.titulo
                  }}</label>
                  <textarea
                    class="otz-campo__controle cliente-cresce"
                    appCresceComOTexto
                    [id]="'cfg-secao-' + s.id"
                    rows="4"
                    [maxLength]="limiteDaSecao"
                    [attr.placeholder]="exemploDa(s.id)"
                    [value]="textos()[s.id]"
                    (input)="mudarSecao(s.id, valorDe($event))"
                  ></textarea>
                  <p class="otz-kpi__referencia" data-contador>
                    {{ textos()[s.id].length }}/{{ limiteDaSecao }}
                  </p>
                </div>
              }
            </section>
          }
          @case (3) {
            <section class="otz-card" aria-labelledby="cfg-horario" data-passo="horario">
              <h2 class="otz-secao__titulo" id="cfg-horario">Horário de atendimento</h2>
              <ul class="cliente-lista">
                @for (d of dias(); track d.dia; let i = $index) {
                  <li class="cliente-linha" [attr.data-dia]="d.dia">
                    <label class="cliente-linha__topo">
                      <span class="cliente-linha__nome">{{ rotuloDoDia[d.dia] }}</span>
                      <input
                        type="checkbox"
                        [checked]="d.aberto"
                        [attr.aria-label]="'Aberto na ' + rotuloDoDia[d.dia]"
                        (change)="alternarDia(i, $any($event.target).checked)"
                      />
                    </label>
                    @if (d.aberto) {
                      @for (f of d.faixas; track $index; let j = $index) {
                        <div class="cliente-acoes">
                          <input
                            class="otz-campo__controle"
                            type="time"
                            [value]="f[0]"
                            [attr.aria-label]="'Abre, faixa ' + (j + 1) + ', ' + rotuloDoDia[d.dia]"
                            (input)="mudarHora(i, j, 0, valorDe($event))"
                          />
                          <span aria-hidden="true">às</span>
                          <input
                            class="otz-campo__controle"
                            type="time"
                            [value]="f[1]"
                            [attr.aria-label]="
                              'Fecha, faixa ' + (j + 1) + ', ' + rotuloDoDia[d.dia]
                            "
                            (input)="mudarHora(i, j, 1, valorDe($event))"
                          />
                        </div>
                      }
                      @if (d.faixas.length < 2) {
                        <button type="button" class="cliente-link" (click)="acrescentarFaixa(i)">
                          Acrescentar outra faixa (depois do almoço, por exemplo)
                        </button>
                      }
                    }
                  </li>
                }
              </ul>
              <p class="otz-kpi__referencia" data-fuso-resumo>
                Fuso: {{ rotuloDoFuso() }}.
                @if (!editandoFuso()) {
                  <button
                    type="button"
                    class="cliente-link"
                    data-fuso-alterar
                    (click)="editandoFuso.set(true)"
                  >
                    Alterar
                  </button>
                }
              </p>
              @if (editandoFuso()) {
                <div class="otz-campo">
                  <label class="otz-campo__rotulo" for="cfg-fuso">Fuso horário</label>
                  <select
                    class="otz-campo__controle"
                    id="cfg-fuso"
                    (change)="fuso.set(valorDe($event))"
                  >
                    @for (f of fusos(); track f.valor) {
                      <option [value]="f.valor" [selected]="fuso() === f.valor">
                        {{ f.rotulo }}
                      </option>
                    }
                  </select>
                </div>
              }
              <div class="otz-card" data-previa aria-live="polite">
                <h3 class="otz-secao__titulo">Como vai ficar</h3>
                <ul class="cliente-lista">
                  @for (d of dias(); track d.dia) {
                    <li data-previa-dia [attr.data-dia]="d.dia">
                      <strong>{{ rotuloDoDia[d.dia] }}:</strong>
                      {{ d.aberto ? resumo(d.faixas) : 'fechado' }}
                    </li>
                  }
                </ul>
                <p class="otz-kpi__referencia" data-previa-frase>{{ frase() }}</p>
              </div>
            </section>
          }
          @case (5) {
            <section class="otz-card" aria-labelledby="cfg-ignorados" data-passo="ignorados">
              <h2 class="otz-secao__titulo" id="cfg-ignorados">Números ignorados</h2>
              @if (numeroId(); as id) {
                <app-numeros-ignorados [numeroId]="id" />
              }
            </section>
          }
          @default {
            <section class="otz-card" aria-labelledby="cfg-mensagens" data-passo="mensagens">
              <h2 class="otz-secao__titulo" id="cfg-mensagens">Mensagens e avisos</h2>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cfg-passar"
                  >Mensagem ao passar para a equipe (obrigatória)</label
                >
                <textarea
                  class="otz-campo__controle"
                  id="cfg-passar"
                  rows="3"
                  required
                  [attr.aria-invalid]="mensagemVazia() ? true : null"
                  [maxLength]="limiteMensagem"
                  [value]="mensagemAoPassar()"
                  (input)="mensagemAoPassar.set(valorDe($event))"
                ></textarea>
                @if (mensagemVazia()) {
                  <p class="otz-campo__erro" data-erro-mensagem>
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Escreva a mensagem
                    que o cliente recebe.
                  </p>
                }
                <p class="otz-kpi__referencia">
                  O que o cliente lê quando a IA chama a equipe. {{ mensagemAoPassar().length }}/{{
                    limiteMensagem
                  }}
                </p>
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cfg-aviso"
                  >Avisar quando um cliente esperar (minutos)</label
                >
                <input
                  class="otz-campo__controle"
                  id="cfg-aviso"
                  type="number"
                  inputmode="numeric"
                  min="1"
                  max="240"
                  [value]="avisarMin()"
                  (input)="avisarMin.set(numeroDe($event))"
                />
              </div>
            </section>
          }
        }

        @if (!naEtapaDosIgnorados()) {
          <div class="cliente-acoes cliente-acoes--fixa">
            @if (guiado()) {
              @if (passo() > 1) {
                <button
                  type="button"
                  class="otz-botao otz-botao--secundario cliente-alvo"
                  data-voltar
                  (click)="voltar()"
                >
                  Voltar
                </button>
              }
              @if (passo() < total) {
                <button type="submit" class="otz-botao cliente-alvo" data-continuar>
                  Continuar
                </button>
              } @else {
                <button
                  type="submit"
                  class="otz-botao cliente-alvo"
                  data-salvar
                  [disabled]="salvando()"
                >
                  {{ salvando() ? 'Salvando…' : 'Salvar' }}
                </button>
              }
            } @else {
              <button
                type="submit"
                class="otz-botao cliente-alvo"
                data-salvar
                [disabled]="salvando()"
              >
                {{ salvando() ? 'Salvando…' : 'Salvar' }}
              </button>
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-descartar
                [disabled]="!sujaAgora()"
                (click)="descartar(passo())"
              >
                Descartar alterações
              </button>
            }
          </div>
        }
      </form>
    }
  `,
})
export class ConfigurarPage implements ComAlteracoesPendentes {
  private readonly servico = inject(ConfigurarService);
  private readonly numeros = inject(NumerosService);
  protected readonly painel = inject(PainelDoClienteService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly total = 4;
  protected readonly modos = MODOS_ESCOLHIDOS;
  protected readonly rotulos = ROTULO_DO_COMO_RESPONDE;
  protected readonly rotuloDoDia = ROTULO_DO_DIA;
  protected readonly limiteInstrucoes = LIMITE_INSTRUCOES;
  protected readonly limiteDaSecao = LIMITE_DA_SECAO;
  protected readonly secoes = SECOES_DA_BASE;
  protected readonly limiteMensagem = LIMITE_MENSAGEM;

  protected readonly passo = signal(1);
  // No modo guiado só as quatro etapas do passo a passo; a dos números ignorados abre depois do primeiro salvar
  protected readonly abas = computed(() => (this.guiado() ? ETAPAS.slice(0, this.total) : ETAPAS));
  // Modo guiado (D5): enquanto a IA nunca foi salva (o passo "revisar as instruções" do Início ainda aberto)
  protected readonly guiado = computed(() => iaPorConfigurar(this.painel.painel()));
  protected readonly pendente = signal<number | null>(null);
  protected readonly editandoFuso = signal(false);
  protected readonly textoSalvo = signal('Salvo.');
  protected readonly carregando = signal(true);
  protected readonly salvando = signal(false);
  protected readonly salvo = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly erroDeCarga = signal<string | null>(null);

  protected readonly como = signal<ComoResponde>('ia_primeiro');
  protected readonly acompanhado = signal(false);
  protected readonly instrucoes = signal('');
  // A base em seções (I4); o servidor guarda o texto composto (informacoes)
  protected readonly textos = signal<TextosDaBase>(lerBase(''));
  protected readonly informacoes = computed(() => comporBase(this.textos()));
  // O aviso segue o que está salvo no servidor (o passo "base" do painel), não o que está digitado na tela
  // U5 lote 2 (U4): é do número que se configura, não do cliente inteiro (o passo "base" olha o principal)
  protected readonly servidorSemServicos = computed(
    () => this.painel.iaDoNumero(this.numeroId())?.com_servicos === false,
  );
  // A base da tela veio com respostas do cadastro ainda não salvas: a etapa conta como alterada até salvar
  protected readonly sugerida = signal(false);
  // U19c: o exemplo em cinza de cada seção vem do modelo do segmento da conta; sem ele (conta sem modelo), o da tela
  private readonly exemplosDoModelo = signal<Partial<Record<SecaoDaBase, string>>>({});
  protected readonly dias = signal<DiaEditavel[]>([]);
  protected readonly fuso = signal('America/Sao_Paulo');
  protected readonly mensagemAoPassar = signal('');
  protected readonly avisarMin = signal(10);

  // Spec O, O7 (CAO7.2): cada número tem a sua configuração; o primeiro vale até a pessoa escolher outro
  protected readonly escolhido = signal<number | null>(null);
  protected readonly numeroId = computed(() => {
    const lista = this.numeros.lista();
    const id = this.escolhido();
    return id !== null && lista.some((n) => n.id === id) ? id : (lista[0]?.id ?? null);
  });
  protected readonly listaDeNumeros = computed(() => this.numeros.lista());
  // "Copiar a configuração de outro número": o número de onde copiar (o primeiro dos outros até escolher)
  protected readonly origemEscolhida = signal<number | null>(null);
  protected readonly origemDaCopia = computed(() => {
    const outros = this.numeros.lista().filter((n) => n.id !== this.numeroId());
    const id = this.origemEscolhida();
    return id !== null && outros.some((n) => n.id === id) ? id : (outros[0]?.id ?? null);
  });
  protected readonly outrosNumeros = computed(() => this.numeros.lista().filter((n) => n.id !== this.numeroId()));
  protected readonly copiando = signal(false);
  protected readonly confirmandoCopia = signal(false);
  protected readonly semNumero = computed(
    () => !this.numeros.carregando() && this.numeros.lista().length === 0 && !this.numeros.erro(),
  );
  // O fuso atual do número entra na lista mesmo fora dela, para a tela não trocar o que está gravado sem a pessoa pedir
  protected readonly fusos = computed(() =>
    FUSOS_DO_BRASIL.some((f) => f.valor === this.fuso())
      ? FUSOS_DO_BRASIL
      : [{ valor: this.fuso(), rotulo: this.fuso() }, ...FUSOS_DO_BRASIL],
  );
  protected readonly frase = computed(() =>
    fraseDoHorario(this.acompanhado() ? 'acompanhado' : this.como()),
  );
  protected readonly resumo = resumoDoDia;
  protected readonly naEtapaDosIgnorados = computed(
    () => ETAPAS[this.passo() - 1].nome === 'ignorados',
  );
  protected readonly mensagemVazia = computed(
    () =>
      ETAPAS[this.passo() - 1].nome === 'mensagens' &&
      this.tentouSalvar() &&
      !this.mensagemAoPassar().trim(),
  );
  private readonly tentouSalvar = signal(false);
  protected readonly rotuloDoFuso = computed(() =>
    this.fuso() === FUSO_PADRAO
      ? 'Horário de Brasília'
      : (this.fusos().find((f) => f.valor === this.fuso())?.rotulo ?? this.fuso()),
  );

  // O que cada etapa tem na tela agora e o que estava salvo: a diferença é "alteração não salva"
  private readonly base = signal<Record<Etapa, string> | null>(null);
  private readonly suja = computed(() => {
    const base = this.base();
    const agora = this.fotografia();
    return (Object.keys(agora) as Etapa[]).filter((e) => base !== null && base[e] !== agora[e]);
  });
  protected readonly sujaAgora = computed(() =>
    this.suja().includes(ETAPAS[this.passo() - 1].nome),
  );
  private ultima: AtendimentoDoCliente | null = null;

  private carregadoDe: number | null = null;

  constructor() {
    // O Início leva ao horário (?passo=3); passo fora de 1 a 4 é ignorado
    const consulta = inject(ActivatedRoute).snapshot.queryParamMap;
    const porNome = ETAPAS.findIndex((e) => e.nome === consulta.get('etapa'));
    const pedido = Number(consulta.get('passo'));
    if (porNome >= 0) this.passo.set(porNome + 1);
    else if (Number.isInteger(pedido) && pedido >= 1 && pedido <= this.total)
      this.passo.set(pedido);
    this.numeros.carregar();
    effect(() => {
      const id = this.numeroId();
      if (id === null || id === this.carregadoDe) return;
      this.carregadoDe = id;
      untracked(() => this.carregar(id));
    });
    effect(() => {
      if (this.numeros.erro()) {
        untracked(() => {
          this.erroDeCarga.set(this.numeros.erro());
          this.carregando.set(false);
        });
      }
    });
  }

  protected escolherNumero(id: number | null): void {
    if (id === null || id === this.numeroId() || this.alteracoesPendentes() || this.copiando()) return;
    this.confirmandoCopia.set(false);
    this.salvo.set(false);
    this.erro.set(null);
    this.escolhido.set(id);
  }

  // Spec O, O7 (CAO7.2): a configuração do outro número passa para este (o servidor confere que os dois são do cliente)
  protected copiar(): void {
    const destino = this.numeroId();
    const origem = this.origemDaCopia();
    if (destino === null || origem === null || this.copiando()) return;
    this.copiando.set(true);
    this.erro.set(null);
    this.servico.copiar(destino, origem).subscribe({
      next: (c) => {
        this.copiando.set(false);
        // A resposta de um número que já não é o da tela não entra nele
        if (this.numeroId() !== destino) return;
        this.confirmandoCopia.set(false);
        this.aplicar(c);
        this.textoSalvo.set('Configuração copiada.');
        this.salvo.set(true);
        this.painel.carregar(true).subscribe();
      },
      error: (e: unknown) => {
        this.copiando.set(false);
        this.erro.set(erroAmigavel(e));
      },
    });
  }

  private carregar(id: number): void {
    this.carregando.set(true);
    this.servico.obter(id).subscribe({
      next: (c) => {
        this.aplicar(c);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.erroDeCarga.set(
          mensagemErro(e, 'Não foi possível carregar a configuração. Tente de novo.'),
        );
        this.carregando.set(false);
      },
    });
  }

  protected exemploDa(id: SecaoDaBase): string | null {
    const doModelo = this.exemplosDoModelo()[id]?.trim();
    return doModelo || (this.secoes.find((s) => s.id === id)?.exemplo ?? null);
  }

  // preservarSabe: a resposta é de outra etapa; o texto sugerido ainda não salvo da etapa "sabe" fica na tela
  private aplicar(c: AtendimentoDoCliente, preservarSabe = false): void {
    // Só o GET traz os exemplos; a resposta de uma gravação ou da cópia não os apaga
    if (c.exemplos_das_secoes) this.exemplosDoModelo.set(c.exemplos_das_secoes);
    if (!preservarSabe) this.ultima = c;
    else if (this.ultima)
      this.ultima = {
        ...c,
        instrucoes: this.ultima.instrucoes,
        informacoes: this.ultima.informacoes,
        base_sugerida: this.ultima.base_sugerida,
      };
    for (const e of ETAPAS) if (!(preservarSabe && e.nome === 'sabe')) this.aplicarEtapa(c, e.nome);
    if (!preservarSabe) this.sugerida.set(c.base_sugerida === true);
    this.horarioOriginal = c.horario;
    this.fixarSalvo();
  }

  // O que a tela tem de sugerido não está salvo: a fotografia do salvo difere da tela
  private fixarSalvo(): void {
    const salvo = this.fotografia();
    this.base.set(this.sugerida() ? { ...salvo, sabe: SUGERIDA_NAO_SALVA } : salvo);
  }

  private aplicarEtapa(c: AtendimentoDoCliente, etapa: Etapa): void {
    if (etapa === 'como') {
      this.acompanhado.set(c.como_responde === 'acompanhado');
      if (c.como_responde !== 'acompanhado') this.como.set(c.como_responde);
    } else if (etapa === 'sabe') {
      this.instrucoes.set(c.instrucoes ?? '');
      this.textos.set(lerBase(c.informacoes));
    } else if (etapa === 'horario') {
      this.fuso.set(c.fuso || FUSO_PADRAO);
      this.dias.set(
        DIAS_DA_SEMANA.map((dia) => {
          const faixas = (c.horario?.[dia] ?? []).map((f) => [f[0], f[1]] as FaixaDeHorario);
          return { dia, aberto: faixas.length > 0, faixas };
        }),
      );
    } else {
      this.mensagemAoPassar.set(c.mensagem_ao_passar ?? '');
      this.avisarMin.set(c.avisar_sem_resposta_min ?? 10);
    }
  }

  private fotografia(): Record<Etapa, string> {
    return {
      como: JSON.stringify([this.acompanhado() ? null : this.como()]),
      sabe: JSON.stringify([this.instrucoes(), this.informacoes()]),
      horario: JSON.stringify([this.horarioParaGravar(), this.fuso()]),
      mensagens: JSON.stringify([this.mensagemAoPassar(), this.avisarMin()]),
      ignorados: '',
    };
  }

  alteracoesPendentes(): boolean {
    return this.suja().length > 0;
  }

  protected avisarAoFecharAba(evento: BeforeUnloadEvent): void {
    if (this.alteracoesPendentes()) evento.preventDefault();
  }

  // Aba clicada: no guiado só a atual e as anteriores; no livre, com alteração na etapa, pergunta antes
  protected irPara(destino: number): void {
    if (destino === this.passo()) return;
    if (this.guiado()) {
      if (destino < this.passo()) {
        this.mudarDeEtapa(destino);
        this.aoTopoDoPasso();
      }
      return;
    }
    if (this.sujaAgora()) this.pendente.set(destino);
    else this.mudarDeEtapa(destino);
  }

  private mudarDeEtapa(destino: number): void {
    this.pendente.set(null);
    this.salvo.set(false);
    this.erro.set(null);
    this.tentouSalvar.set(false);
    this.passo.set(destino);
  }

  protected descartar(passo: number): void {
    if (this.ultima) this.aplicarEtapa(this.ultima, ETAPAS[passo - 1].nome);
    this.fixarSalvo();
    this.tentouSalvar.set(false);
    this.erro.set(null);
  }

  protected trocarDescartando(): void {
    const destino = this.pendente();
    this.descartar(this.passo());
    if (destino !== null) this.mudarDeEtapa(destino);
  }

  protected trocarSalvando(): void {
    const destino = this.pendente();
    if (destino === null) return;
    this.salvar(() => this.mudarDeEtapa(destino));
  }

  protected enviar(): void {
    if (this.guiado()) this.avancar();
    else this.salvar();
  }

  private horarioOriginal: HorarioDoCliente | null = null;

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected mudarSecao(id: SecaoDaBase, valor: string): void {
    this.textos.update((t) => ({ ...t, [id]: valor }));
  }

  protected numeroDe(evento: Event): number {
    return Number((evento.target as HTMLInputElement).value);
  }

  protected alternarDia(indice: number, aberto: boolean): void {
    this.dias.update((lista) =>
      lista.map((d, i) =>
        i === indice
          ? {
              ...d,
              aberto,
              faixas: aberto && d.faixas.length === 0 ? [['08:00', '18:00']] : d.faixas,
            }
          : d,
      ),
    );
  }

  protected acrescentarFaixa(indice: number): void {
    this.dias.update((lista) =>
      lista.map((d, i) =>
        i === indice ? { ...d, faixas: [...d.faixas, ['13:30', '18:00'] as FaixaDeHorario] } : d,
      ),
    );
  }

  protected mudarHora(indice: number, faixa: number, ponta: 0 | 1, valor: string): void {
    this.dias.update((lista) =>
      lista.map((d, i) => {
        if (i !== indice) return d;
        const faixas = d.faixas.map(
          (f, j) =>
            (j === faixa ? (ponta === 0 ? [valor, f[1]] : [f[0], valor]) : f) as FaixaDeHorario,
        );
        return { ...d, faixas };
      }),
    );
  }

  protected voltar(): void {
    this.passo.update((p) => Math.max(1, p - 1));
    this.aoTopoDoPasso();
  }

  // Spec U5, U1: ao mudar de passo no modo guiado o passo novo abre do começo (título e indicador à vista), não na rolagem do passo anterior
  private aoTopoDoPasso(): void {
    afterNextRender(() => this.host.nativeElement.querySelector('h1')?.scrollIntoView?.({ block: 'start' }), { injector: this.injector });
  }

  protected avancar(): void {
    this.salvo.set(false);
    if (this.passo() < this.total) {
      this.passo.update((p) => p + 1);
      this.aoTopoDoPasso();
      return;
    }
    this.salvar();
  }

  // O horário volta ao formato do servidor: só os dias abertos com faixa, e os feriados como estavam
  private horarioParaGravar(): HorarioDoCliente {
    const horario: HorarioDoCliente = {};
    for (const d of this.dias()) {
      horario[d.dia] = d.aberto ? d.faixas.filter(([a, b]) => a && b) : [];
    }
    const feriados = this.horarioOriginal?.feriados;
    if (feriados) horario.feriados = feriados;
    return horario;
  }

  // Guiado: grava tudo no fim. Livre: grava só os campos da etapa aberta; as outras ficam como estão no servidor.
  private salvar(depois?: () => void): void {
    const etapa = ETAPAS[this.passo() - 1].nome;
    if (etapa === 'ignorados') return;
    this.tentouSalvar.set(true);
    const guiado = this.guiado();
    const incluir = (e: Etapa): boolean => guiado || e === etapa;
    // A mensagem ao passar para a equipe é obrigatória: confere antes do PUT
    if (incluir('mensagens') && !this.mensagemAoPassar().trim()) return;
    const id = this.numeroId();
    if (id === null || this.salvando()) return;
    this.salvando.set(true);
    this.erro.set(null);
    const corpo: GravacaoDoAtendimento = {
      ...(incluir('como') && !this.acompanhado() ? { como_responde: this.como() } : {}),
      ...(incluir('sabe')
        ? { instrucoes: this.instrucoes(), informacoes: this.informacoes() }
        : {}),
      ...(incluir('horario') ? { horario: this.horarioParaGravar(), fuso: this.fuso() } : {}),
      ...(incluir('mensagens')
        ? {
            mensagem_ao_passar: this.mensagemAoPassar().trim(),
            avisar_sem_resposta_min: this.avisarMin(),
          }
        : {}),
    };
    this.servico.gravar(id, corpo).subscribe({
      next: (c) => {
        this.salvando.set(false);
        this.textoSalvo.set(guiado ? 'Configuração salva.' : 'Salvo.');
        this.aplicar(c, !incluir('sabe') && this.sugerida());
        this.salvo.set(true);
        this.editandoFuso.set(false);
        // Salvar pela primeira vez marca o passo "revisar as instruções": o painel se relê para o Início refletir
        this.painel.carregar(true).subscribe();
        depois?.();
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.erro.set(erroAmigavel(e));
      },
    });
  }
}
