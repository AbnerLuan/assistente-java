import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { Ajuda } from '../shared/ajuda/ajuda';
import { cotacaoDoDolar, dataHoraSp } from '../shared/formatos-da-equipe';
import { plural } from '../atendimento/indicadores/formato';
import { dolarDoTexto, emDolar, erroDoCampoNumerico, limitesLegiveis, padraoLegivel, rotuloDoAjuste, textoEmReais } from './ajustes-em-reais';
import { ConfirmacaoComMotivo } from './confirmacao-com-motivo';
import { FRASES, erroDaIa } from './erros-da-ia';
import { RegrasDaAgendaAba } from './regras-da-agenda.aba';
import {
  AjustesPadrao,
  CampoDeAjuste,
  ConfiguracoesDaIaService,
  ModeloEmEdicao,
  ModeloPublicado,
  PreviaDoContexto,
  RegrasFixas,
  SegmentoDaEquipe,
  SegmentoNaLista,
  VersaoPublicada,
} from './configuracoes-da-ia.service';
import { LinhaDaDiferenca, diferencaDeTexto, trechosPendentes } from './diferenca-de-texto';

type Aba = 'regras' | 'agenda' | 'segmentos' | 'ajustes';

export { erroDaIa } from './erros-da-ia';

interface Pendencia {
  acao: 'publicar-regras' | 'voltar-regras' | 'publicar-modelo' | 'voltar-modelo' | 'publicar-ajustes';
  titulo: string;
  mensagem: string;
  rotulo: string;
  versao?: number;
  pendentes?: boolean;
}

const MODELO_VAZIO: ModeloEmEdicao = {
  nome: '',
  regras: '',
  instrucoes: '',
  base_secoes: [],
  retomadas: [],
  mensagem_transferencia: '',
  ajustes: {},
};

function textoDoModelo(m: ModeloEmEdicao): string {
  const partes = [`# Nome\n${m.nome}`, `# Regras\n${m.regras}`, `# Instruções\n${m.instrucoes}`, `# Mensagem de transferência\n${m.mensagem_transferencia}`];
  for (const s of m.base_secoes) partes.push(`# Base: ${s.titulo}\n${s.texto}`);
  for (const r of m.retomadas) partes.push(`# Retomada após ${r.apos_dias} dia(s)\n${r.texto}`);
  for (const [k, v] of Object.entries(m.ajustes)) partes.push(`# Ajuste ${k}\n${v}`);
  return partes.join('\n');
}

function copiar(m: ModeloEmEdicao): ModeloEmEdicao {
  return {
    nome: m.nome,
    regras: m.regras,
    instrucoes: m.instrucoes,
    mensagem_transferencia: m.mensagem_transferencia,
    base_secoes: m.base_secoes.map((s) => ({ ...s })),
    retomadas: m.retomadas.map((r) => ({ ...r })),
    ajustes: { ...m.ajustes },
  };
}

// Spec I2: Configurações › IA. Três abas (regras fixas, modelos de segmento, ajustes padrão). Tudo o que a IA recebe passa por rascunho, prévia e publicação com motivo; nada se
// apaga (voltar publica uma versão nova igual à escolhida). Quem não é administrador vê tudo e não vê os botões de gravar.
@Component({
  selector: 'app-configuracoes-da-ia-page',
  imports: [ConfirmacaoComMotivo, Ajuda, RegrasDaAgendaAba],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .ia__linha {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
      align-items: center;
    }
    .ia__area {
      min-height: 18rem;
      font-family: var(--otz-fonte-mono, monospace);
      width: 100%;
    }
    .ia__area--curta {
      min-height: 7rem;
    }
    .ia__bloco {
      white-space: pre-wrap;
      word-break: break-word;
      font-size: 0.875rem;
      padding: var(--otz-space-sm);
      border-radius: 0.375rem;
    }
    .ia__diff-tirou {
      background: rgba(220, 38, 38, 0.12);
    }
    .ia__diff-pos {
      background: rgba(22, 163, 74, 0.14);
    }
    .ia__diff-linha {
      margin: 0;
      white-space: pre-wrap;
      font-family: var(--otz-fonte-mono, monospace);
      font-size: 0.8125rem;
    }
    .ia__lista {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-xs);
      list-style: none;
      padding: 0;
      margin: 0;
    }
    .ia__secao {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
      padding: var(--otz-space-sm);
      border-radius: 0.5rem;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Configurações da IA</h1>
        <p class="otz-cabecalho-pagina__subtitulo">O que a IA recebe de todos os clientes, de cada segmento e os ajustes padrão. Cada publicação vira uma versão nova.</p>
      </div>
    </header>

    <div class="otz-abas" role="tablist" aria-label="Configurações da IA">
      @for (a of abas; track a.id) {
        <button type="button" role="tab" class="otz-abas__aba" [class.otz-abas__aba--ativa]="aba() === a.id" [attr.aria-selected]="aba() === a.id" [attr.data-aba]="a.id" (click)="irPara(a.id)">{{ a.rotulo }}</button>
      }
    </div>

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span></div>
    }
    @if (ok()) {
      <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-ok><i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ ok() }}</span></div>
    }
    @if (somenteLeitura()) {
      <div class="otz-mensagem otz-mensagem--info" role="status" data-somente-leitura><i class="pi pi-lock" aria-hidden="true"></i><span>Você pode ver tudo, mas só o administrador, ou quem ele autorizar, grava e publica.</span></div>
    }

    @if (pendente(); as p) {
      <app-confirmacao-com-motivo [titulo]="p.titulo" [mensagem]="p.mensagem" [rotulo]="p.rotulo" (confirmada)="confirmar($event)" (cancelada)="pendente.set(null)" />
    }

    @if (aba() === 'regras') {
      @if (regras(); as r) {
        <section class="otz-card" aria-labelledby="ia-regras" data-aba-regras>
          <h2 class="otz-secao__titulo" id="ia-regras">Regras fixas (versão {{ r.publicada.versao }})</h2>
          <p class="otz-kpi__referencia"><app-ajuda chave="ia.camada.regras" [comRotulo]="true" /></p>
          <p class="otz-kpi__referencia">Valem para todos os clientes. Publicada em {{ data(r.publicada.publicado_em) }}@if (r.publicada.publicado_por) { por {{ r.publicada.publicado_por }} } · {{ r.publicada.motivo }}</p>
          @if (r.rascunho) {
            <p class="otz-kpi__referencia" data-tem-rascunho>Rascunho salvo em {{ data(r.rascunho.atualizado_em) }}@if (r.rascunho.atualizado_por) { por {{ r.rascunho.atualizado_por }} }.</p>
          }
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="ia-regras-texto">Texto das regras fixas</label>
            <textarea class="otz-campo__controle ia__area" id="ia-regras-texto" data-texto-regras [value]="textoRegras()" [readOnly]="!r.pode_publicar" [attr.maxlength]="r.texto_max" (input)="textoRegras.set(valorDe($event))"></textarea>
            <span class="otz-kpi__referencia" data-contador>{{ textoRegras().length }} de {{ r.texto_max }} caracteres</span>
          </div>
          <div class="ia__linha">
            @if (r.pode_publicar) {
              <button type="button" class="otz-botao otz-botao--secundario" data-salvar-rascunho [disabled]="ocupado()" (click)="salvarRascunhoDasRegras()">Salvar rascunho</button>
              @if (r.rascunho) {
                <button type="button" class="otz-botao otz-botao--secundario" data-descartar-rascunho [disabled]="ocupado()" (click)="descartarRascunhoDasRegras()">Descartar rascunho</button>
              }
            }
            <button type="button" class="otz-botao otz-botao--secundario" data-ver-previa [disabled]="ocupado() || !textoRegras().trim()" (click)="verPreviaDasRegras()">Ver prévia</button>
            @if (r.pode_publicar) {
              <button type="button" class="otz-botao" data-publicar [disabled]="ocupado() || !textoRegras().trim() || textoRegras().trim() === r.publicada.texto.trim()" (click)="pedirPublicacaoDasRegras()">Publicar</button>
            }
          </div>
        </section>
        @if (previa(); as pv) {
          <section class="otz-card" data-previa>
            <h2 class="otz-secao__titulo">Prévia: um contexto de exemplo montado</h2>
            @for (b of pv.system; track $index) {
              <pre class="ia__bloco">{{ b.text }}</pre>
            }
          </section>
        }
        <section class="otz-card" data-historico>
          <h2 class="otz-secao__titulo">Histórico de versões</h2>
          <ul class="ia__lista">
            @for (v of historico(); track v.versao) {
              <li class="ia__linha" [attr.data-versao]="v.versao">
                <span>v{{ v.versao }} · {{ data(v.publicado_em) }}@if (v.publicado_por) { · {{ v.publicado_por }} } · {{ v.motivo }}</span>
                @if (v.versao !== r.publicada.versao) {
                  <button type="button" class="otz-botao otz-botao--secundario" data-comparar (click)="compararRegras(v.versao)">Comparar com a publicada</button>
                  @if (r.pode_publicar) {
                    <button type="button" class="otz-botao otz-botao--secundario" data-voltar (click)="pedirVoltarRegras(v.versao)">Voltar para esta versão</button>
                  }
                }
              </li>
            }
          </ul>
        </section>
        @if (comparacao(); as c) {
          <section class="otz-card" data-diferenca>
            <h2 class="otz-secao__titulo">{{ c.titulo }}</h2>
            @for (l of c.linhas; track $index) {
              <p class="ia__diff-linha" [class.ia__diff-tirou]="l.tipo === 'tirou'" [class.ia__diff-pos]="l.tipo === 'pos'">{{ l.tipo === 'tirou' ? '− ' : l.tipo === 'pos' ? '+ ' : '  ' }}{{ l.texto }}</p>
            }
          </section>
        }
      }
    }

    @if (aba() === 'agenda') {
      <app-regras-da-agenda-aba />
    }

    @if (aba() === 'segmentos') {
      <section class="otz-card" data-aba-segmentos>
        <h2 class="otz-secao__titulo">Modelos de segmento</h2>
        <p class="otz-kpi__referencia">
          <app-ajuda chave="ia.camada.segmento.regras" [comRotulo]="true" />
          <app-ajuda chave="ia.camada.segmento.textos" [comRotulo]="true" />
          <app-ajuda chave="ia.camada.cliente" [comRotulo]="true" />
        </p>
        <ul class="ia__lista">
          @for (s of segmentos(); track s.segmento) {
            <li class="ia__linha" [attr.data-segmento]="s.segmento">
              <button type="button" class="otz-botao otz-botao--secundario" data-abrir-segmento (click)="abrirSegmento(s.segmento)">{{ s.nome ?? s.segmento }}</button>
              <span class="otz-kpi__referencia">{{ s.versao ? 'versão ' + s.versao : 'ainda não publicado' }}@if (s.com_rascunho) { · com rascunho } · {{ plural(s.clientes, 'cliente', 'clientes') }}, {{ plural(s.numeros, 'número', 'números') }}</span>
            </li>
          }
        </ul>
        <div class="ia__linha">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="ia-novo-segmento">Novo segmento (chave: letras minúsculas, números e _)</label>
            <input class="otz-campo__controle" id="ia-novo-segmento" data-novo-segmento autocomplete="off" maxlength="40" [value]="novaChave()" (input)="novaChave.set(valorDe($event))" />
          </div>
          <button type="button" class="otz-botao otz-botao--secundario" data-criar-segmento [disabled]="!novaChave().trim()" (click)="novoSegmento()">Novo segmento</button>
        </div>
      </section>

      @if (segmento(); as s) {
        <section class="otz-card" [attr.data-editor-segmento]="s.segmento">
          <h2 class="otz-secao__titulo">{{ modelo().nome || s.segmento }}@if (s.publicada) { (versão {{ s.publicada.versao }}) }</h2>
          <p class="otz-kpi__referencia" data-uso>Usado por {{ plural(s.uso.clientes, 'cliente', 'clientes') }}, em {{ plural(s.uso.numeros, 'número', 'números') }}.</p>
          @if (s.rascunho) {
            <p class="otz-kpi__referencia" data-tem-rascunho>Rascunho salvo em {{ data(s.rascunho.atualizado_em) }}@if (s.rascunho.atualizado_por) { por {{ s.rascunho.atualizado_por }} }.</p>
          }
          <fieldset class="ia__secao" [disabled]="!s.pode_publicar">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ia-m-nome">Nome</label>
              <input class="otz-campo__controle" id="ia-m-nome" data-m-nome maxlength="80" [value]="modelo().nome" (input)="mudar('nome', valorDe($event))" />
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ia-m-regras">Regras do segmento (valem acima das instruções do cliente)</label>
              <textarea class="otz-campo__controle ia__area" id="ia-m-regras" data-m-regras [value]="modelo().regras" (input)="mudar('regras', valorDe($event))"></textarea>
              <span class="otz-kpi__referencia" data-contador-regras>{{ modelo().regras.length }} de {{ s.texto_max }} caracteres</span>
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ia-m-instrucoes">Instruções de exemplo (copiadas para cada cliente novo)</label>
              <textarea class="otz-campo__controle ia__area ia__area--curta" id="ia-m-instrucoes" data-m-instrucoes [value]="modelo().instrucoes" (input)="mudar('instrucoes', valorDe($event))"></textarea>
              <span class="otz-kpi__referencia">{{ modelo().instrucoes.length }} de {{ s.texto_max }} caracteres</span>
            </div>
            <h3 class="otz-secao__titulo">Seções de base de exemplo</h3>
            @for (sec of modelo().base_secoes; track $index) {
              <div class="ia__secao" data-secao>
                <input class="otz-campo__controle" aria-label="Título da seção" placeholder="Título" maxlength="80" [value]="sec.titulo" (input)="mudarSecao($index, 'titulo', valorDe($event))" />
                <textarea class="otz-campo__controle ia__area--curta" aria-label="Texto da seção" [value]="sec.texto" (input)="mudarSecao($index, 'texto', valorDe($event))"></textarea>
                <div><button type="button" class="otz-botao otz-botao--secundario" data-tirar-secao (click)="tirarSecao($index)">Tirar a seção</button></div>
              </div>
            }
            <div><button type="button" class="otz-botao otz-botao--secundario" data-nova-secao [disabled]="modelo().base_secoes.length >= 12" (click)="novaSecao()">Nova seção</button></div>
            <h3 class="otz-secao__titulo">Retomadas (até 3)</h3>
            @for (ret of modelo().retomadas; track $index) {
              <div class="ia__secao" data-retomada>
                <label class="otz-campo__rotulo">Depois de quantos dias (1 a 30)
                  <input class="otz-campo__controle" type="number" min="1" max="30" [value]="ret.apos_dias" (input)="mudarRetomada($index, 'apos_dias', valorDe($event))" />
                </label>
                <textarea class="otz-campo__controle ia__area--curta" aria-label="Texto da retomada" maxlength="500" [value]="ret.texto" (input)="mudarRetomada($index, 'texto', valorDe($event))"></textarea>
                <div><button type="button" class="otz-botao otz-botao--secundario" data-tirar-retomada (click)="tirarRetomada($index)">Tirar a retomada</button></div>
              </div>
            }
            <div><button type="button" class="otz-botao otz-botao--secundario" data-nova-retomada [disabled]="modelo().retomadas.length >= 3" (click)="novaRetomada()">Nova retomada</button></div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ia-m-mensagem">Mensagem ao passar para a equipe</label>
              <input class="otz-campo__controle" id="ia-m-mensagem" data-m-mensagem maxlength="500" [value]="modelo().mensagem_transferencia" (input)="mudar('mensagem_transferencia', valorDe($event))" />
            </div>
            @if (ajustes(); as aj) {
              <h3 class="otz-secao__titulo">Ajustes deste modelo (vazio = o padrão)</h3>
              @for (c of aj.campos; track c.chave) {
                <div class="otz-campo">
                  <label class="otz-campo__rotulo" [for]="'ia-aj-' + c.chave">{{ rotuloAjuste(c) }} (padrão: {{ padraoEmVigor(c, aj) }})</label>
                  <input class="otz-campo__controle" [id]="'ia-aj-' + c.chave" [attr.data-m-ajuste]="c.chave" [value]="valorNaTela('modelo', c)" (input)="mudarCampo('modelo', c, valorDe($event))" />
                </div>
              }
            }
          </fieldset>
          <div class="ia__linha">
            @if (s.pode_publicar) {
              <button type="button" class="otz-botao otz-botao--secundario" data-salvar-rascunho [disabled]="ocupado()" (click)="salvarRascunhoDoSegmento()">Salvar rascunho</button>
              @if (s.rascunho) {
                <button type="button" class="otz-botao otz-botao--secundario" data-descartar-rascunho [disabled]="ocupado()" (click)="descartarRascunhoDoSegmento()">Descartar rascunho</button>
              }
            }
            <button type="button" class="otz-botao otz-botao--secundario" data-ver-previa [disabled]="ocupado()" (click)="verPreviaDoSegmento()">Ver prévia</button>
            @if (s.pode_publicar) {
              <button type="button" class="otz-botao" data-publicar [disabled]="ocupado()" (click)="pedirPublicacaoDoModelo()">Publicar</button>
            }
          </div>
        </section>
        @if (previa(); as pv) {
          <section class="otz-card" data-previa>
            <h2 class="otz-secao__titulo">Prévia: um contexto de exemplo montado</h2>
            @for (b of pv.system; track $index) {
              <pre class="ia__bloco">{{ b.text }}</pre>
            }
          </section>
        }
        <section class="otz-card" data-historico>
          <h2 class="otz-secao__titulo">Histórico de versões</h2>
          <ul class="ia__lista">
            @for (v of historico(); track v.versao) {
              <li class="ia__linha" [attr.data-versao]="v.versao">
                <span>v{{ v.versao }} · {{ data(v.publicado_em) }}@if (v.publicado_por) { · {{ v.publicado_por }} } · {{ v.motivo }}</span>
                @if (v.versao !== s.publicada?.versao) {
                  <button type="button" class="otz-botao otz-botao--secundario" data-comparar (click)="compararModelo(v.versao)">Comparar com a publicada</button>
                  @if (s.pode_publicar) {
                    <button type="button" class="otz-botao otz-botao--secundario" data-voltar (click)="pedirVoltarModelo(v.versao)">Voltar para esta versão</button>
                  }
                }
              </li>
            }
          </ul>
        </section>
        @if (comparacao(); as c) {
          <section class="otz-card" data-diferenca>
            <h2 class="otz-secao__titulo">{{ c.titulo }}</h2>
            @for (l of c.linhas; track $index) {
              <p class="ia__diff-linha" [class.ia__diff-tirou]="l.tipo === 'tirou'" [class.ia__diff-pos]="l.tipo === 'pos'">{{ l.tipo === 'tirou' ? '− ' : l.tipo === 'pos' ? '+ ' : '  ' }}{{ l.texto }}</p>
            }
          </section>
        }
      }
    }

    @if (aba() === 'ajustes') {
      @if (ajustes(); as aj) {
        <section class="otz-card" data-aba-ajustes>
          <h2 class="otz-secao__titulo">Ajustes padrão@if (aj.publicada) { (versão {{ aj.publicada.versao }}) }</h2>
          <p class="otz-kpi__referencia"><app-ajuda chave="ia.camada.ajustes" [comRotulo]="true" /></p>
          <p class="otz-kpi__referencia">Valem para quem não tem ajuste próprio. Cada publicação vira uma versão nova.</p>
          <fieldset class="ia__secao" [disabled]="!aj.pode_publicar">
            @for (c of aj.campos; track c.chave) {
              <div class="otz-campo">
                <label class="otz-campo__rotulo" [for]="'ia-ajp-' + c.chave">{{ rotuloAjuste(c) }}</label>
                @if (c.tipo === 'modelo') {
                  <select class="otz-campo__controle" [id]="'ia-ajp-' + c.chave" [attr.data-ajuste]="c.chave" (change)="mudarPadrao(c.chave, valorDe($event))">
                    @for (m of aj.modelos; track m.id) {
                      <option [value]="m.id" [selected]="valorDoPadrao(c.chave) === m.id">{{ m.nome }}</option>
                    }
                  </select>
                } @else {
                  <input class="otz-campo__controle" [id]="'ia-ajp-' + c.chave" [attr.data-ajuste]="c.chave" inputmode="decimal" [value]="valorNaTela('padrao', c)" [attr.aria-invalid]="erroDoAjuste(c.chave) ? 'true' : null" [attr.aria-describedby]="erroDoAjuste(c.chave) ? 'ia-ajp-erro-' + c.chave : null" (input)="mudarCampo('padrao', c, valorDe($event))" />
                  @if (erroDoAjuste(c.chave); as e) {
                    <p class="otz-campo__erro" role="alert" [id]="'ia-ajp-erro-' + c.chave" [attr.data-erro-ajuste]="c.chave">{{ e }}</p>
                  }
                }
                <span class="otz-kpi__referencia" [attr.data-explicacao]="c.chave">{{ c.explicacao }} Padrão de fábrica: {{ padraoDeFabrica(c) }}.@if (limitesDe(c); as l) { {{ l }} }</span>
              </div>
            }
          </fieldset>
          @if (aj.pode_publicar) {
            <div class="ia__linha">
              <button type="button" class="otz-botao" data-publicar [disabled]="ocupado()" (click)="pedirPublicacaoDosAjustes()">Publicar ajustes</button>
            </div>
          }
        </section>
        <section class="otz-card" data-historico>
          <h2 class="otz-secao__titulo">Histórico de versões</h2>
          <ul class="ia__lista">
            @for (v of aj.historico; track v.versao) {
              <li [attr.data-versao]="v.versao">v{{ v.versao }} · {{ data(v.publicado_em) }}@if (v.publicado_por) { · {{ v.publicado_por }} } · {{ v.motivo }}</li>
            }
          </ul>
        </section>
      }
    }
  `,
})
export class ConfiguracoesDaIaPage {
  private readonly servico = inject(ConfiguracoesDaIaService);
  // Spec U5, U27 (CAU5.27.3): as datas no fuso de Brasília, "29/11/2026 14:58"
  protected readonly data = dataHoraSp;

  protected readonly abas: { id: Aba; rotulo: string }[] = [
    { id: 'regras', rotulo: 'Regras fixas' },
    { id: 'agenda', rotulo: 'Regras da agenda' },
    { id: 'segmentos', rotulo: 'Modelos de segmento' },
    { id: 'ajustes', rotulo: 'Ajustes padrão' },
  ];
  protected readonly aba = signal<Aba>('regras');
  protected readonly erro = signal('');
  protected readonly ok = signal('');
  protected readonly ocupado = signal(false);
  protected readonly pendente = signal<Pendencia | null>(null);
  protected readonly previa = signal<PreviaDoContexto | null>(null);
  protected readonly comparacao = signal<{ titulo: string; linhas: LinhaDaDiferenca[] } | null>(null);
  protected readonly historico = signal<VersaoPublicada[]>([]);

  protected readonly regras = signal<RegrasFixas | null>(null);
  protected readonly textoRegras = signal('');

  protected readonly segmentos = signal<SegmentoNaLista[]>([]);
  protected readonly segmento = signal<SegmentoDaEquipe | null>(null);
  protected readonly modelo = signal<ModeloEmEdicao>(MODELO_VAZIO);
  protected readonly novaChave = signal('');

  protected readonly ajustes = signal<AjustesPadrao | null>(null);
  protected readonly plural = plural;
  protected readonly rotuloAjuste = rotuloDoAjuste;
  // Spec X, lote 4 (X15): o limite diário é digitado em reais (cotação da ficha) e guardado em dólar; o texto digitado fica à parte para o campo não mudar sob os dedos
  private readonly cotacao = cotacaoDoDolar();
  private readonly digitados = signal<Record<string, string>>({});
  private readonly padroes = signal<Record<string, string | number>>({});

  protected readonly caminhoDoSegmento = computed(() => {
    const s = this.segmento();
    return s ? ConfiguracoesDaIaService.caminhoDoSegmento(s.segmento) : '';
  });

  protected readonly somenteLeitura = computed(() => {
    const aba = this.aba();
    if (aba === 'agenda') return false;
    if (aba === 'ajustes') return this.ajustes() !== null && !this.ajustes()!.pode_publicar;
    return this.regras() !== null && !this.regras()!.pode_publicar;
  });

  constructor() {
    this.carregarRegras();
  }

  // A versão em que a edição começou: a do rascunho, se há; senão a publicada. O servidor recusa (409) se outra saiu no meio.
  private baseDasRegras(): number | undefined {
    const r = this.regras();
    return r?.rascunho?.base_versao ?? r?.publicada.versao;
  }

  private baseDoModelo(): number | undefined {
    const s = this.segmento();
    return s?.rascunho?.base_versao ?? s?.publicada?.versao;
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement).value;
  }

  private limpar(): void {
    this.erro.set('');
    this.ok.set('');
    this.previa.set(null);
    this.comparacao.set(null);
    this.pendente.set(null);
  }

  private readonly falha = (e: unknown): void => {
    this.ocupado.set(false);
    this.erro.set(erroDaIa(e));
  };

  protected irPara(aba: Aba): void {
    this.limpar();
    this.aba.set(aba);
    if (aba === 'regras') this.carregarRegras();
    if (aba === 'segmentos') this.carregarSegmentos();
    if (aba === 'ajustes') this.carregarAjustes();
  }

  // --- regras fixas ---

  private carregarRegras(): void {
    this.servico.regras().subscribe({
      next: (r) => {
        this.regras.set(r);
        this.textoRegras.set(r.rascunho?.texto ?? r.publicada.texto);
      },
      error: this.falha,
    });
    this.servico.versoes(ConfiguracoesDaIaService.caminhoDasRegras()).subscribe({ next: (v) => this.historico.set(v), error: this.falha });
  }

  protected salvarRascunhoDasRegras(): void {
    this.executar(
      this.servico.salvarRascunho<RegrasFixas>(ConfiguracoesDaIaService.caminhoDasRegras(), { texto: this.textoRegras(), base_versao: this.baseDasRegras() }),
      'Rascunho salvo.',
      (r) => this.regras.set(r),
    );
  }

  protected descartarRascunhoDasRegras(): void {
    this.executar(this.servico.descartarRascunho(ConfiguracoesDaIaService.caminhoDasRegras()), 'Rascunho descartado.', () => this.carregarRegras());
  }

  protected verPreviaDasRegras(): void {
    this.limpar();
    this.servico.previa(ConfiguracoesDaIaService.caminhoDasRegras(), { texto: this.textoRegras() }).subscribe({ next: (p) => this.previa.set(p), error: this.falha });
  }

  protected pedirPublicacaoDasRegras(): void {
    this.limpar();
    this.pendente.set({
      acao: 'publicar-regras',
      titulo: 'Publicar as regras fixas',
      mensagem: 'Vale para todos os clientes imediatamente.\nO primeiro pedido de cada número depois disso custa um pouco mais (o cache do contexto recomeça).',
      rotulo: 'Publicar para todos',
    });
  }

  protected pedirVoltarRegras(versao: number): void {
    this.limpar();
    this.pendente.set({
      acao: 'voltar-regras',
      versao,
      titulo: `Voltar para a versão ${versao}`,
      mensagem: `Publica uma versão nova com o texto da versão ${versao}. Vale para todos os clientes imediatamente.`,
      rotulo: 'Voltar para esta versão',
    });
  }

  protected compararRegras(versao: number): void {
    this.comparacao.set(null);
    this.servico.versao<{ texto: string }>(ConfiguracoesDaIaService.caminhoDasRegras(), versao).subscribe({
      next: (v) => {
        const atual = this.regras()?.publicada;
        if (!atual) return;
        this.comparacao.set({ titulo: `Da versão ${versao} para a publicada (${atual.versao})`, linhas: diferencaDeTexto(v.texto, atual.texto) });
      },
      error: this.falha,
    });
  }

  // --- modelos de segmento ---

  private carregarSegmentos(): void {
    this.servico.segmentos().subscribe({ next: (l) => this.segmentos.set(l), error: this.falha });
    this.carregarAjustes();
    if (!this.regras()) this.carregarRegras();
  }

  protected abrirSegmento(chave: string): void {
    this.limpar();
    this.servico.segmento(chave).subscribe({ next: (s) => this.mostrarSegmento(s), error: this.falha });
    this.servico.versoes(ConfiguracoesDaIaService.caminhoDoSegmento(chave)).subscribe({ next: (v) => this.historico.set(v), error: this.falha });
  }

  private mostrarSegmento(s: SegmentoDaEquipe): void {
    this.segmento.set(s);
    const base: ModeloEmEdicao = s.rascunho ?? s.publicada ?? MODELO_VAZIO;
    this.modelo.set(copiar(base));
  }

  protected novoSegmento(): void {
    this.limpar();
    const chave = this.novaChave().trim();
    if (!/^[a-z0-9_]{1,40}$/.test(chave)) {
      this.erro.set(FRASES['segmento_invalido']);
      return;
    }
    this.segmento.set({ segmento: chave, publicada: null, rascunho: null, uso: { clientes: 0, numeros: 0 }, pode_publicar: this.regras()?.pode_publicar ?? false, texto_max: 20000 });
    this.modelo.set(copiar(MODELO_VAZIO));
    this.historico.set([]);
  }

  protected mudar(campo: 'nome' | 'regras' | 'instrucoes' | 'mensagem_transferencia', valor: string): void {
    this.modelo.update((m) => ({ ...m, [campo]: valor }));
  }

  protected novaSecao(): void {
    this.modelo.update((m) => ({ ...m, base_secoes: [...m.base_secoes, { chave: this.chaveLivre(m), titulo: '', texto: '' }] }));
  }

  private chaveLivre(m: ModeloEmEdicao): string {
    let n = m.base_secoes.length + 1;
    while (m.base_secoes.some((s) => s.chave === `secao_${n}`)) n++;
    return `secao_${n}`;
  }

  protected mudarSecao(i: number, campo: 'titulo' | 'texto', valor: string): void {
    this.modelo.update((m) => ({ ...m, base_secoes: m.base_secoes.map((s, j) => (j === i ? { ...s, [campo]: valor } : s)) }));
  }

  protected tirarSecao(i: number): void {
    this.modelo.update((m) => ({ ...m, base_secoes: m.base_secoes.filter((_, j) => j !== i) }));
  }

  protected novaRetomada(): void {
    this.modelo.update((m) => {
      const ultimo = m.retomadas.length ? m.retomadas[m.retomadas.length - 1].apos_dias : 0;
      return { ...m, retomadas: [...m.retomadas, { apos_dias: Math.min(ultimo + 1, 30), texto: '' }] };
    });
  }

  protected mudarRetomada(i: number, campo: 'apos_dias' | 'texto', valor: string): void {
    this.modelo.update((m) => ({
      ...m,
      retomadas: m.retomadas.map((r, j) => (j === i ? { ...r, [campo]: campo === 'apos_dias' ? Number(valor) : valor } : r)),
    }));
  }

  protected tirarRetomada(i: number): void {
    this.modelo.update((m) => ({ ...m, retomadas: m.retomadas.filter((_, j) => j !== i) }));
  }

  protected mudarAjuste(chave: string, valor: string): void {
    this.modelo.update((m) => {
      const ajustes = { ...m.ajustes };
      if (valor.trim() === '') delete ajustes[chave];
      else ajustes[chave] = this.converter(chave, valor);
      return { ...m, ajustes };
    });
  }

  private converter(chave: string, valor: string): string | number {
    const campo = this.ajustes()?.campos.find((c) => c.chave === chave);
    return campo && campo.tipo !== 'modelo' ? Number(valor.replace(',', '.')) : valor.trim();
  }

  protected salvarRascunhoDoSegmento(): void {
    const s = this.segmento();
    if (!s) return;
    this.executar(
      this.servico.salvarRascunho<SegmentoDaEquipe>(this.caminhoDoSegmento(), { ...copiar(this.modelo()), base_versao: this.baseDoModelo() }),
      'Rascunho salvo.',
      (novo) => this.segmento.set(novo),
    );
  }

  protected descartarRascunhoDoSegmento(): void {
    const s = this.segmento();
    if (!s) return;
    this.executar(this.servico.descartarRascunho(this.caminhoDoSegmento()), 'Rascunho descartado.', () => this.abrirSegmento(s.segmento));
  }

  protected verPreviaDoSegmento(): void {
    this.limpar();
    this.servico.previa(this.caminhoDoSegmento(), copiar(this.modelo())).subscribe({ next: (p) => this.previa.set(p), error: this.falha });
  }

  private pendentesDoModelo(m: ModeloEmEdicao): string[] {
    return trechosPendentes(m.regras, m.instrucoes, m.mensagem_transferencia, ...m.base_secoes.map((s) => `${s.titulo}\n${s.texto}`), ...m.retomadas.map((r) => r.texto));
  }

  protected pedirPublicacaoDoModelo(): void {
    const s = this.segmento();
    if (!s) return;
    this.limpar();
    const pendentes = this.pendentesDoModelo(this.modelo());
    const linhas = [
      `As regras do segmento valem na hora para ${s.uso.numeros === 1 ? 'o' : 'os'} ${plural(s.uso.numeros, 'número', 'números')} de ${plural(s.uso.clientes, 'cliente', 'clientes')} do segmento, se as regras do nicho estiverem ligadas.`,
      'Os textos do modelo (instruções, base, mensagem de transferência e retomada) não mudam nos números que já existem: são copiados para os números criados daqui para frente. Um cliente atual só recebe a versão nova quando a equipe clica em Aplicar na ficha dele, e só nos campos que ele não mudou.',
    ];
    if (pendentes.length) {
      linhas.push(`Atenção: ainda há ${pendentes.length} trecho(s) entre colchetes por escrever (${pendentes.slice(0, 3).join(', ')}). Publicar assim mesmo?`);
    }
    this.pendente.set({
      acao: 'publicar-modelo',
      titulo: 'Publicar o modelo do segmento',
      mensagem: linhas.join('\n'),
      rotulo: pendentes.length ? 'Publicar assim mesmo' : 'Publicar',
      pendentes: pendentes.length > 0,
    });
  }

  protected pedirVoltarModelo(versao: number): void {
    const s = this.segmento();
    if (!s) return;
    this.limpar();
    this.servico.versao<ModeloPublicado>(this.caminhoDoSegmento(), versao).subscribe({
      next: (v) => {
        const pendentes = this.pendentesDoModelo(v);
        const linhas = [`Publica uma versão nova com o conteúdo da versão ${versao}. Vale na hora para ${plural(s.uso.clientes, 'cliente', 'clientes')}.`];
        if (pendentes.length) linhas.push(`Atenção: essa versão tem ${pendentes.length} trecho(s) entre colchetes por escrever.`);
        this.pendente.set({ acao: 'voltar-modelo', versao, titulo: `Voltar para a versão ${versao}`, mensagem: linhas.join('\n'), rotulo: 'Voltar para esta versão', pendentes: pendentes.length > 0 });
      },
      error: this.falha,
    });
  }

  protected compararModelo(versao: number): void {
    const s = this.segmento();
    if (!s?.publicada) return;
    const atual = s.publicada;
    this.servico.versao<ModeloPublicado>(this.caminhoDoSegmento(), versao).subscribe({
      next: (v) => this.comparacao.set({ titulo: `Da versão ${versao} para a publicada (${atual.versao})`, linhas: diferencaDeTexto(textoDoModelo(v), textoDoModelo(atual)) }),
      error: this.falha,
    });
  }

  // --- ajustes padrão ---

  private carregarAjustes(): void {
    this.servico.ajustes().subscribe({
      next: (a) => {
        this.ajustes.set(a);
        this.padroes.set({ ...a.valores });
        this.digitadosDosPadroes.set({});
      },
      error: this.falha,
    });
  }

  protected valorDoPadrao(chave: string): string | number {
    return this.padroes()[chave] ?? '';
  }

  protected padraoDeFabrica(c: CampoDeAjuste): string {
    // O modelo aparece pelo nome ("Claude Sonnet 5"), não pelo id; sem o nome na lista, o id
    if (c.tipo === 'modelo') return this.ajustes()?.modelos.find((m) => m.id === c.padrao)?.nome ?? String(c.padrao);
    return padraoLegivel(c, this.cotacao);
  }

  protected limitesDe(c: CampoDeAjuste): string {
    return limitesLegiveis(c, this.cotacao);
  }

  protected padraoEmVigor(c: CampoDeAjuste, aj: AjustesPadrao): string | number {
    const v = aj.valores[c.chave];
    return emDolar(c.chave) && typeof v === 'number' ? textoEmReais(v, this.cotacao) : (v ?? '');
  }

  // O que o campo mostra: o valor como está, ou (no limite diário) o texto em reais; o digitado vale enquanto ainda corresponde ao valor guardado
  protected valorNaTela(escopo: 'padrao' | 'modelo', c: CampoDeAjuste): string | number {
    const atual = escopo === 'padrao' ? this.padroes()[c.chave] : this.modelo().ajustes[c.chave];
    if (!emDolar(c.chave)) return atual ?? '';
    const esperado = typeof atual === 'number' && Number.isFinite(atual) ? atual : null;
    const digitado = this.digitados()[`${escopo}:${c.chave}`];
    if (digitado !== undefined && dolarDoTexto(digitado, this.cotacao) === esperado) return digitado;
    return esperado === null ? '' : textoEmReais(esperado, this.cotacao);
  }

  // O que foi digitado nos campos numéricos dos ajustes padrão, e o erro de cada um (vazio = vale). Quem nunca foi editado vem do servidor e não tem erro.
  private readonly digitadosDosPadroes = signal<Record<string, string>>({});
  private readonly errosDosAjustes = computed<Record<string, string>>(() => {
    const campos = this.ajustes()?.campos ?? [];
    const erros: Record<string, string> = {};
    for (const [chave, texto] of Object.entries(this.digitadosDosPadroes())) {
      const campo = campos.find((c) => c.chave === chave);
      const erro = campo && campo.tipo !== 'modelo' ? erroDoCampoNumerico(campo, texto, this.cotacao) : '';
      if (erro) erros[chave] = erro;
    }
    return erros;
  });

  protected erroDoAjuste(chave: string): string {
    return this.errosDosAjustes()[chave] ?? '';
  }

  protected mudarCampo(escopo: 'padrao' | 'modelo', c: CampoDeAjuste, texto: string): void {
    if (escopo === 'padrao') this.digitadosDosPadroes.update((d) => ({ ...d, [c.chave]: texto }));
    if (!emDolar(c.chave)) {
      if (escopo === 'padrao') this.mudarPadrao(c.chave, texto);
      else this.mudarAjuste(c.chave, texto);
      return;
    }
    this.digitados.update((d) => ({ ...d, [`${escopo}:${c.chave}`]: texto }));
    const dolar = dolarDoTexto(texto, this.cotacao);
    if (escopo === 'padrao') {
      this.padroes.update((p) => ({ ...p, [c.chave]: dolar ?? Number.NaN }));
      return;
    }
    this.modelo.update((m) => {
      const ajustes = { ...m.ajustes };
      if (texto.trim() === '') delete ajustes[c.chave];
      else ajustes[c.chave] = dolar ?? Number.NaN;
      return { ...m, ajustes };
    });
  }

  protected mudarPadrao(chave: string, valor: string): void {
    this.padroes.update((p) => ({ ...p, [chave]: this.converter(chave, valor) }));
  }

  protected pedirPublicacaoDosAjustes(): void {
    this.limpar();
    if (Object.keys(this.errosDosAjustes()).length) {
      this.erro.set('Corrija os campos marcados antes de publicar os ajustes padrão.');
      return;
    }
    this.pendente.set({ acao: 'publicar-ajustes', titulo: 'Publicar os ajustes padrão', mensagem: 'Valem para todos os números sem ajuste próprio.', rotulo: 'Publicar' });
  }

  // --- confirmação com motivo ---

  protected confirmar(motivo: string): void {
    const p = this.pendente();
    if (!p) return;
    this.pendente.set(null);
    switch (p.acao) {
      case 'publicar-regras':
        this.executar(
          this.servico.publicar(ConfiguracoesDaIaService.caminhoDasRegras(), { texto: this.textoRegras(), motivo, base_versao: this.baseDasRegras() }),
          'Regras publicadas: valem para todos os clientes.',
          () => this.carregarRegras(),
        );
        break;
      case 'voltar-regras':
        this.executar(this.servico.voltar(ConfiguracoesDaIaService.caminhoDasRegras(), p.versao ?? 0, { motivo }), `Voltou para a versão ${p.versao}: publicada como versão nova.`, () => this.carregarRegras());
        break;
      case 'publicar-modelo':
        this.executar(
          this.servico.publicar(this.caminhoDoSegmento(), { ...copiar(this.modelo()), motivo, base_versao: this.baseDoModelo(), confirmar_texto_pendente: !!p.pendentes }),
          'Modelo publicado.',
          () => this.depoisDePublicarModelo(),
        );
        break;
      case 'voltar-modelo':
        this.executar(
          this.servico.voltar(this.caminhoDoSegmento(), p.versao ?? 0, { motivo, confirmar_texto_pendente: !!p.pendentes }),
          `Voltou para a versão ${p.versao}: publicada como versão nova.`,
          () => this.depoisDePublicarModelo(),
        );
        break;
      case 'publicar-ajustes':
        this.executar(this.servico.publicarAjustes({ ajustes: this.padroes(), motivo }), 'Ajustes padrão publicados.', (a) => {
          this.ajustes.set(a);
          this.padroes.set({ ...a.valores });
          this.digitadosDosPadroes.set({});
        });
        break;
    }
  }

  private depoisDePublicarModelo(): void {
    const s = this.segmento();
    if (s) {
      this.servico.segmento(s.segmento).subscribe({ next: (novo) => this.mostrarSegmento(novo), error: this.falha });
      this.servico.versoes(ConfiguracoesDaIaService.caminhoDoSegmento(s.segmento)).subscribe({ next: (v) => this.historico.set(v) });
    }
    this.servico.segmentos().subscribe({ next: (l) => this.segmentos.set(l) });
  }

  private executar<T>(chamada: Observable<T>, sucesso: string, aoTerminar: (r: T) => void): void {
    this.erro.set('');
    this.ok.set('');
    this.ocupado.set(true);
    chamada.subscribe({
      next: (r) => {
        this.ocupado.set(false);
        this.ok.set(sucesso);
        aoTerminar(r);
      },
      error: this.falha,
    });
  }
}
