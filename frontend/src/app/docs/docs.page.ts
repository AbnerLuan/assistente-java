import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { ActivatedRoute, Router } from '@angular/router';
import { map } from 'rxjs';
import { AcaoEmpresa, PerfilInstalacao, SituacaoIntegracao } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService, perfilDoStatus } from '../core/status.service';
import { GLOSSARIO, ancoraDoTitulo, duracao } from '../shared/ajuda/textos';
import { Apoio } from '../shared/ajuda/apoio';
import { ComoFunciona } from '../shared/ajuda/como-funciona';
import { DocsMarkdown } from './docs-markdown';
import { AssistenteService, LIMITE_PERGUNTA_ASSISTENTE, TEXTO_NAO_CONFIGURADA } from './assistente.service';
import {
  IntegracaoService,
  PRAZO_TESTE_INTEGRACAO_S,
  ROTULO_DESCARTE,
  erroDeTexto,
} from './integracao.service';
import { ROTULO_ERRO_PEDIDO } from '../atendimento/rotulos-pedido';

// Spec 40, D13: os títulos `##` do markdown (fora de blocos de código), com o id que a página dá a cada um.
export function titulosDoGuia(texto: string): { id: string; titulo: string }[] {
  const itens: { id: string; titulo: string }[] = [];
  let emCodigo = false;
  for (const linha of texto.split(/\r?\n/)) {
    if (/^\s*(```|~~~)/.test(linha)) emCodigo = !emCodigo;
    if (emCodigo) continue;
    const m = /^##\s+(.+?)\s*#*\s*$/.exec(linha);
    if (!m) continue;
    const titulo = m[1].replace(/\[([^\]]*)\]\([^)]*\)/g, '$1').replace(/[*`]/g, '').replace(/(^|\s)_+|_+(?=\s|$)/g, '$1').trim();
    const id = ancoraDoTitulo(titulo);
    if (titulo && id) itens.push({ id, titulo });
  }
  return itens;
}

export type AbaDocs = 'guia' | 'integracao' | 'assistente';

const ROTULO_ACAO: Record<AcaoEmpresa, string> = {
  responder: 'Responder',
  nao_responder: 'Não responder',
  transferir: 'Transferir',
};

const ROTULO_MODO: Record<string, string> = { sombra: 'Sombra', real: 'Real' };

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

function tempo(ms: number | null | undefined): string {
  if (ms === null || ms === undefined) return '-';
  return ms < 1000 ? `${ms} ms` : `${(ms / 1000).toLocaleString('pt-BR', { maximumFractionDigits: 1 })} s`;
}

// hasOwn: o valor vem do servidor e não pode casar com constructor, toString etc. do protótipo; fora
// do contrato, aparece cru.
function rotuloDe(mapa: Record<string, string>, chave: string): string {
  return Object.hasOwn(mapa, chave) ? mapa[chave] : chave;
}

// O guia vem do backend (docs/guia.md no PESSOAL, docs/guia-atendimento.md no ATENDIMENTO): uma
// fonte só, nada de conteúdo copiado aqui. Cada título ganha um id (o "Ver na documentação" da
// ajuda abre /docs#<id>) e, com fragmento na URL, a página rola até ele.
//
// Spec 28: o contrato da aba é sempre o v2 (gateway); a Situação e o teste seguem o modo do servidor.
//
// Spec 17: no ATENDIMENTO, quem pode ver a função atendimento_integracao ganha a aba Integração
// (/docs?aba=integracao), com o contrato do endpoint da empresa, a configuração, o teste e os
// últimos erros. Com uma aba só, a tela fica sem a barra de abas.
@Component({
  selector: 'app-docs-page',
  imports: [DatePipe, NgTemplateOutlet, Apoio, ComoFunciona, DocsMarkdown],
  providers: [IntegracaoService, AssistenteService],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './docs.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" id="docs-titulo" tabindex="-1">Documentação</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          @if (comAbas()) {
            O guia de uso deste painel e, para quem integra, o contrato com o sistema da empresa.
          } @else {
            O guia de uso deste painel.
          }
        </p>
      </div>
    </header>

    @if (comAbas()) {
      <div class="otz-abas" role="tablist" aria-label="Abas da documentação" (keydown)="teclaNasAbas($event)">
        <button
          class="otz-abas__aba"
          role="tab"
          type="button"
          id="docs-aba-guia"
          data-aba="guia"
          [attr.aria-selected]="aba() === 'guia'"
          [attr.tabindex]="aba() === 'guia' ? 0 : -1"
          [attr.aria-controls]="aba() === 'guia' ? 'docs-painel-guia' : null"
          (click)="irPara('guia')"
        >
          Guia
        </button>
        @if (podeIntegracao()) {
        <button
          class="otz-abas__aba"
          role="tab"
          type="button"
          id="docs-aba-integracao"
          data-aba="integracao"
          [attr.aria-selected]="aba() === 'integracao'"
          [attr.tabindex]="aba() === 'integracao' ? 0 : -1"
          [attr.aria-controls]="aba() === 'integracao' ? 'docs-painel-integracao' : null"
          (click)="irPara('integracao')"
        >
          Integração
        </button>
        }
        @if (podeAssistente()) {
          <button
            class="otz-abas__aba"
            role="tab"
            type="button"
            id="docs-aba-assistente"
            data-aba="assistente"
            [attr.aria-selected]="aba() === 'assistente'"
            [attr.tabindex]="aba() === 'assistente' ? 0 : -1"
            [attr.aria-controls]="aba() === 'assistente' ? 'docs-painel-assistente' : null"
            (click)="irPara('assistente')"
          >
            Pergunte à IA
          </button>
        }
      </div>
      @if (aba() === 'assistente') {
        <div
          class="docs__painel"
          role="tabpanel"
          id="docs-painel-assistente"
          aria-labelledby="docs-aba-assistente"
          data-aba-conteudo="assistente"
        >
          <ng-container [ngTemplateOutlet]="assistenteTpl" />
        </div>
      } @else if (aba() === 'integracao') {
        <div
          class="docs__painel"
          role="tabpanel"
          id="docs-painel-integracao"
          aria-labelledby="docs-aba-integracao"
          data-aba-conteudo="integracao"
        >
          <ng-container [ngTemplateOutlet]="integracaoTpl" />
        </div>
      } @else {
        <div class="docs__painel" role="tabpanel" id="docs-painel-guia" aria-labelledby="docs-aba-guia">
          <ng-container [ngTemplateOutlet]="guiaTpl" />
        </div>
      }
    } @else {
      <ng-container [ngTemplateOutlet]="guiaTpl" />
    }

    <ng-template #guiaTpl>
      <section class="otz-card" aria-label="Guia">
        @if (carregando()) {
          <div class="otz-estado" aria-busy="true">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
            <p class="otz-estado__titulo">Carregando o guia</p>
            <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto otz-esqueleto--bloco"></span>
          </div>
        } @else if (erro(); as mensagem) {
          <div class="otz-estado" role="alert">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
            <p class="otz-estado__titulo">Não conseguimos carregar o guia</p>
            <p class="otz-estado__texto docs__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarGuia()">
              Tentar de novo
            </button>
          </div>
        } @else if (vazio(texto())) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">O guia está vazio</p>
            <p class="otz-estado__texto">Avise quem cuida do servidor.</p>
          </div>
        } @else {
          <div class="docs__guia">
            @if (sumario().length) {
              <!-- Spec 40, D13: sumário dos títulos ## do guia; fixo a partir de 1024 px, select no celular -->
              <nav class="docs__sumario" aria-label="Sumário do guia" data-sumario>
                <ul class="docs__sumario-lista">
                  @for (t of sumario(); track t.id) {
                    <li>
                      <a class="docs__sumario-link" [href]="'#' + t.id" (click)="irParaTitulo($event, t.id)">{{ t.titulo }}</a>
                    </li>
                  }
                </ul>
              </nav>
              <div class="otz-campo docs__sumario-select" data-sumario-select>
                <label class="otz-campo__rotulo" for="docs-ir-para">Ir para…</label>
                <select class="otz-campo__controle" id="docs-ir-para" (change)="irParaTitulo($event, valorDe($event))">
                  <option value="" selected>Ir para…</option>
                  @for (t of sumario(); track t.id) {
                    <option [value]="t.id">{{ t.titulo }}</option>
                  }
                </select>
              </div>
            }
            <app-docs-markdown [texto]="texto()" (ready)="aoRenderizar()" />
          </div>
        }
      </section>
      <!-- Spec 38, D10: o vocabulário usado nas telas -->
      <section class="otz-card" aria-labelledby="docs-glossario" data-glossario>
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="docs-glossario">Glossário</h2>
        </div>
        <div class="otz-tabela-rolagem">
          <table class="otz-tabela otz-tabela--compacta" aria-labelledby="docs-glossario">
            <thead>
              <tr>
                <th scope="col">Termo</th>
                <th scope="col">Significado</th>
              </tr>
            </thead>
            <tbody>
              @for (g of glossario; track g[0]) {
                <tr>
                  <th scope="row">{{ g[0] }}</th>
                  <td>{{ g[1] }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      </section>
    </ng-template>

    <ng-template #situacaoGatewayTpl let-s>
      <div class="otz-tabela-rolagem docs__rolagem">
        <table
          class="otz-tabela otz-tabela--compacta"
          aria-labelledby="integracao-situacao"
          data-situacao
          data-modo="gateway"
        >
          <tbody>
            <tr>
              <th scope="row">Modo</th>
              <td>Gateway, retorno por callback</td>
            </tr>
            <tr>
              <th scope="row">Base</th>
              <td class="docs__quebra"><code>{{ baseGateway(s.url) }}</code></td>
            </tr>
            <tr>
              <th scope="row">Autenticação</th>
              <td class="docs__quebra"><code>{{ s.auth_url }}</code></td>
            </tr>
            @for (d of definicoes(s); track d.chave) {
              <tr [attr.data-definido]="d.chave">
                <th scope="row">{{ d.rotulo }}</th>
                <td>
                  @if (d.definido) {
                    <span class="otz-tag otz-tag--concluido otz-tag--pequena">
                      <i class="pi pi-check-circle" aria-hidden="true"></i>Definido
                    </span>
                  } @else {
                    <span class="otz-tag otz-tag--pequena">
                      <i class="pi pi-circle" aria-hidden="true"></i>Não definido
                    </span>
                  }
                </td>
              </tr>
            }
            <tr>
              <th scope="row">URL de retorno</th>
              <td class="docs__quebra" data-url-retorno>
                @if (s.url_retorno) {
                  <code>{{ s.url_retorno }}</code>
                } @else {
                  <em>Não configurada</em>
                }
                <span class="docs__detalhe">Endereço fixo, sem token: é o mesmo para todos os retornos.</span>
              </td>
            </tr>
            <tr>
              <th scope="row">Token de retorno</th>
              <td class="docs__quebra" data-token-retorno>
                Vai no cabeçalho <code>Authorization: Bearer &lt;token&gt;</code> de cada retorno.
                <span class="docs__detalhe">O token é entregue pelo administrador por canal seguro e nunca aparece no painel.</span>
              </td>
            </tr>
            @if (s.token_valido_ate) {
              <tr>
                <th scope="row">Login atual vale até</th>
                <td class="otz-num">{{ s.token_valido_ate | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
              </tr>
            }
            <tr>
              <th scope="row">Tempo limite</th>
              <td class="otz-num">{{ duracaoTexto(s.timeout_s) }}</td>
            </tr>
            <tr>
              <th scope="row">Concorrência</th>
              <td>{{ s.concorrencia }} pedidos ao mesmo tempo</td>
            </tr>
            <tr>
              <th scope="row">Versão do contrato</th>
              <td class="otz-num">{{ s.versao_contrato }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="docs__bloco" data-descartados>
        <h3 class="otz-secao__titulo" id="integracao-descartados">Retornos descartados</h3>
        @if (descartados().length) {
          <div class="otz-tabela-rolagem docs__rolagem">
            <table class="otz-tabela otz-tabela--compacta" aria-labelledby="integracao-descartados">
              <thead>
                <tr>
                  <th scope="col">Data</th>
                  <th scope="col">Motivo</th>
                  <th scope="col">idPedido</th>
                </tr>
              </thead>
              <tbody>
                @for (d of descartados(); track $index) {
                  <tr>
                    <td class="otz-num docs__sem-quebra">{{ d.em | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
                    <td class="docs__palavra">{{ rotuloDescarte(d.codigo) }}</td>
                    <td class="docs__quebra"><code>{{ d.id_pedido ?? '-' }}</code></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhum retorno descartado</p>
            <p class="otz-estado__texto">Quando um retorno do gateway for recusado, o motivo aparece aqui, sem o conteúdo.</p>
          </div>
        }
      </div>
    </ng-template>

    <ng-template #assistenteTpl>
      <section class="otz-card">
        <app-como-funciona chave="docs.assistente.comoFunciona" />
      </section>

      <section class="otz-card" aria-labelledby="assistente-titulo" data-assistente>
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="assistente-titulo" tabindex="-1">Pergunte à IA</h2>
          @if (assistente.situacao(); as s) {
            @if (s.configurada) {
              <div class="otz-secao__contadores">
                <span class="otz-tag otz-tag--neutra" data-tokens-mes>
                  {{ tokensDoMes(s.tokens_do_mes?.total ?? 0) }} tokens no mês
                </span>
              </div>
            }
          }
        </div>
        @if (assistente.carregandoSituacao()) {
          <div class="otz-estado" aria-busy="true">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
            <p class="otz-estado__titulo">Carregando a assistente</p>
            <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            <span class="otz-esqueleto"></span>
          </div>
        } @else if (assistente.erroSituacao(); as mensagem) {
          <div class="otz-estado" role="alert">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
            <p class="otz-estado__titulo">Não conseguimos carregar a assistente</p>
            <p class="otz-estado__texto docs__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarAssistente()">
              Tentar de novo
            </button>
          </div>
        } @else if (assistente.situacao(); as s) {
          @if (!s.configurada) {
            <div class="otz-estado" data-nao-configurada>
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
              <p class="otz-estado__titulo">{{ textoNaoConfigurada }}</p>
              <p class="otz-estado__texto">Quem cuida do servidor precisa configurar a chave da Anthropic.</p>
            </div>
          } @else {
            @if (assistente.fios().length) {
              <div class="docs__bloco" data-fios>
                <h3 class="otz-secao__titulo" id="assistente-fios">Conversas anteriores</h3>
                <ul class="docs__assistente-lista" aria-labelledby="assistente-fios">
                  @for (f of assistente.fios(); track f.fio_id) {
                    <li>
                      <button
                        class="otz-botao otz-botao--secundario docs__assistente-fio"
                        type="button"
                        [attr.data-fio]="f.fio_id"
                        [attr.aria-current]="f.fio_id === assistente.fioAtual() ? 'true' : null"
                        [disabled]="assistente.perguntando()"
                        (click)="assistente.abrirFio(f.fio_id)"
                      >
                        <span class="docs__texto">{{ f.titulo }}</span>
                        <span class="docs__detalhe">{{ f.ultima_em | date: 'dd/MM/yyyy HH:mm' }}</span>
                      </button>
                    </li>
                  }
                </ul>
                <button
                  class="otz-botao otz-botao--secundario"
                  type="button"
                  data-acao="nova-conversa"
                  [disabled]="assistente.perguntando() || !assistente.fioAtual()"
                  (click)="novaConversa()"
                >
                  Nova conversa
                </button>
              </div>
            }

            @if (assistente.carregandoFio()) {
              <p class="otz-estado__texto" role="status" aria-busy="true">Abrindo a conversa…</p>
            }
            @if (assistente.mensagens().length) {
              <ol class="docs__assistente-conversa" aria-label="Conversa com a assistente" data-conversa>
                @for (m of assistente.mensagens(); track $index) {
                  <li class="docs__assistente-msg" [attr.data-papel]="m.papel">
                    @if (m.papel === 'user') {
                      <p class="docs__assistente-autor">Você</p>
                      <p class="docs__assistente-pergunta docs__texto">{{ m.texto }}</p>
                    } @else {
                      <p class="docs__assistente-autor">Assistente técnica</p>
                      <app-docs-markdown [texto]="m.texto" [daIA]="true" />
                      @if (m.fontes.length) {
                        <details class="docs__assistente-detalhes" data-detalhes>
                          <summary>Detalhes técnicos</summary>
                          <ul>
                            @for (f of m.fontes; track $index) {
                              <li class="docs__texto">
                                <code>{{ f.ferramenta }}</code>
                                @if (argumentosTexto(f.argumentos); as args) {
                                  <span class="docs__detalhe">{{ args }}</span>
                                }
                                <span class="docs__detalhe">{{ f.tamanho_saida }} caracteres lidos</span>
                              </li>
                            }
                          </ul>
                        </details>
                      }
                    }
                  </li>
                }
              </ol>
            }

            @if (assistente.perguntando()) {
              <p class="docs__assistente-analisando" role="status" data-analisando>
                <i class="pi pi-spin pi-spinner" aria-hidden="true"></i> Analisando…
              </p>
            }
            @if (assistente.erro(); as e) {
              <div
                class="otz-mensagem docs__aviso"
                [class.otz-mensagem--alerta]="e.tipo !== 'erro'"
                [class.otz-mensagem--erro]="e.tipo === 'erro'"
                role="alert"
                [attr.data-erro]="e.tipo"
              >
                <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>{{ e.mensagem }}</span>
              </div>
            }

            <form class="docs__assistente-form" (submit)="perguntar($event)">
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="assistente-pergunta">Sua pergunta</label>
                <textarea
                  id="assistente-pergunta"
                  class="otz-campo__controle"
                  rows="3"
                  [maxLength]="limitePergunta"
                  placeholder="Por exemplo: por que o número da Ana não respondeu às 14h?"
                  [value]="pergunta()"
                  [disabled]="assistente.perguntando()"
                  (input)="digitou($event)"
                  (keydown)="teclaNaPergunta($event)"
                ></textarea>
              </div>
              <button
                class="otz-botao otz-botao--primario"
                type="submit"
                data-acao="perguntar"
                [disabled]="assistente.perguntando() || !pergunta().trim()"
              >
                Perguntar
              </button>
            </form>
          }
        }
      </section>
    </ng-template>

    <ng-template #integracaoTpl>
      <section class="otz-card">
        <app-como-funciona chave="docs.integracao.comoFunciona" />
      </section>

      <section class="otz-card" aria-labelledby="integracao-situacao">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="integracao-situacao" tabindex="-1">Situação</h2>
          @if (!integracao.carregandoSituacao() && !integracao.erroSituacao() && situacao(); as s) {
            <div class="otz-secao__contadores">
              @if (s.provedor === 'nuvem') {
                <span class="otz-tag otz-tag--neutra">IA na nuvem</span>
              } @else if (s.configurado) {
                <span class="otz-tag otz-tag--concluido">
                  <i class="pi pi-check-circle" aria-hidden="true"></i>Configurado
                </span>
              } @else {
                <span class="otz-tag otz-tag--externo">
                  <i class="pi pi-clock" aria-hidden="true"></i>Não configurado
                </span>
              }
            </div>
          }
        </div>
        @if (integracao.carregandoSituacao()) {
          <div class="otz-estado" aria-busy="true">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
            <p class="otz-estado__titulo">Carregando a configuração</p>
            <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
          </div>
        } @else if (integracao.erroSituacao(); as mensagem) {
          <div class="otz-estado" role="alert">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
            <p class="otz-estado__titulo">Não conseguimos carregar a configuração</p>
            <p class="otz-estado__texto docs__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarSituacao()">
              Tentar de novo
            </button>
          </div>
        } @else if (situacao(); as s) {
          @if (s.provedor === 'nuvem') {
            <div class="otz-mensagem otz-mensagem--info" role="status" data-aviso="nuvem">
              <i class="pi pi-info-circle" aria-hidden="true"></i
              ><span>Esta instalação responde com a IA na nuvem; o endpoint da empresa não é chamado.</span>
            </div>
          } @else {
            @if (!s.configurado) {
              <div class="otz-mensagem otz-mensagem--alerta docs__aviso" role="status" data-aviso="sem-endpoint">
                <i class="pi pi-exclamation-triangle" aria-hidden="true"></i
                ><span>O endpoint da empresa ainda não está configurado no servidor.</span>
              </div>
            }
            @if (s.modo_integracao === 'gateway') {
              <ng-container [ngTemplateOutlet]="situacaoGatewayTpl" [ngTemplateOutletContext]="{ $implicit: s }" />
            } @else {
            <div class="otz-tabela-rolagem docs__rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-labelledby="integracao-situacao" data-situacao>
                <tbody>
                  <tr>
                    <th scope="row">Provedor</th>
                    <td>Sistema da empresa</td>
                  </tr>
                  <tr>
                    <th scope="row">URL do endpoint</th>
                    <td class="docs__quebra">
                      @if (s.url) {
                        <code>{{ s.url }}</code>
                      } @else {
                        <em>Não configurada</em>
                      }
                    </td>
                  </tr>
                  <tr>
                    <th scope="row">Cabeçalho de autenticação</th>
                    <td class="docs__palavra">
                      @if (s.cabecalho_auth) {
                        <code>{{ s.cabecalho_auth }}</code>
                      } @else {
                        <em>Nenhum</em>
                      }
                    </td>
                  </tr>
                  <tr>
                    <th scope="row">Credencial</th>
                    <td>
                      @if (s.auth_definida) {
                        <span class="otz-tag otz-tag--concluido otz-tag--pequena">
                          <i class="pi pi-check-circle" aria-hidden="true"></i>Definida
                        </span>
                      } @else {
                        <span class="otz-tag otz-tag--pequena">
                          <i class="pi pi-circle" aria-hidden="true"></i>Não definida
                        </span>
                      }
                    </td>
                  </tr>
                  <tr>
                    <th scope="row">Tempo limite</th>
                    <td class="otz-num">{{ duracaoTexto(s.timeout_s) }}</td>
                  </tr>
                  <tr>
                    <th scope="row">Concorrência</th>
                    <td>{{ s.concorrencia }} pedidos ao mesmo tempo</td>
                  </tr>
                  <tr>
                    <th scope="row">Versão do contrato</th>
                    <td class="otz-num">{{ s.versao_contrato }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            }
          }
        }
      </section>

      @if (empresa() && podeTestar()) {
        <section class="otz-card" aria-labelledby="integracao-teste">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="integracao-teste">Testar integração</h2>
            <div class="otz-secao__acoes">
              <button
                class="otz-botao"
                type="button"
                data-acao="testar"
                aria-describedby="integracao-teste-apoio"
                [disabled]="integracao.testando() || !situacao()?.configurado"
                [attr.aria-busy]="integracao.testando() ? 'true' : null"
                (click)="testar()"
              >
                @if (integracao.testando()) {
                  <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Testando…
                } @else {
                  <i class="pi pi-play" aria-hidden="true"></i>Testar integração
                }
              </button>
            </div>
          </div>
          <div class="docs__bloco">
            <app-apoio id="integracao-teste-apoio" chave="docs.integracao.teste" />
            @if (integracao.testando()) {
              <p class="docs__espera" role="status">Aguardando a resposta do endpoint…</p>
            }
            @if (integracao.erroTeste(); as mensagem) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert">
                <i class="pi pi-times-circle" aria-hidden="true"></i><span class="docs__texto">{{ mensagem }}</span>
              </div>
            }
            @if (integracao.resultadoGateway(); as g) {
              <div class="docs__bloco" data-resultado-teste data-modo="gateway">
                @if (g.ok) {
                  <div class="otz-mensagem otz-mensagem--sucesso" role="status">
                    <i class="pi pi-check-circle" aria-hidden="true"></i><span>A autenticação e o envio deram certo.</span>
                  </div>
                } @else {
                  <div class="otz-mensagem otz-mensagem--erro" role="status">
                    <i class="pi pi-times-circle" aria-hidden="true"></i><span>O teste falhou.</span>
                  </div>
                }
                <div class="otz-tabela-rolagem docs__rolagem">
                  <table class="otz-tabela otz-tabela--compacta" aria-label="Etapas do teste">
                    <tbody>
                      <tr data-etapa="autenticacao">
                        <th scope="row">Autenticação</th>
                        <td>
                          @if (g.etapas.autenticacao.ok) {
                            <span class="otz-tag otz-tag--concluido otz-tag--pequena">
                              <i class="pi pi-check-circle" aria-hidden="true"></i>Concluída
                            </span>
                          } @else {
                            <span class="otz-tag otz-tag--erro otz-tag--pequena">
                              <i class="pi pi-times-circle" aria-hidden="true"></i>Erro
                            </span>
                          }
                          @if (g.etapas.autenticacao.erro) {
                            <span class="docs__quebra docs__detalhe">{{ g.etapas.autenticacao.erro }}</span>
                          }
                        </td>
                      </tr>
                      <tr data-etapa="envio">
                        <th scope="row">Envio</th>
                        <td>
                          @if (g.etapas.envio.ok) {
                            <span class="otz-tag otz-tag--concluido otz-tag--pequena">
                              <i class="pi pi-check-circle" aria-hidden="true"></i>Recibo {{ g.etapas.envio.status }}
                            </span>
                          } @else if (g.etapas.autenticacao.ok) {
                            <span class="otz-tag otz-tag--erro otz-tag--pequena">
                              <i class="pi pi-times-circle" aria-hidden="true"></i>Erro
                            </span>
                          } @else {
                            <span class="otz-tag otz-tag--neutra otz-tag--pequena">Não enviado</span>
                          }
                          @if (g.etapas.envio.mensagem_id) {
                            <span class="docs__quebra docs__detalhe">mensagemId <code>{{ g.etapas.envio.mensagem_id }}</code></span>
                          }
                          @if (g.etapas.envio.erro) {
                            <span class="docs__quebra docs__detalhe">{{ g.etapas.envio.erro }}</span>
                          }
                        </td>
                      </tr>
                      <tr data-etapa="retorno">
                        <th scope="row">Retorno</th>
                        <td>
                          @if (g.etapas.retorno.situacao === 'recebido') {
                            <span class="otz-tag otz-tag--concluido otz-tag--pequena">
                              <i class="pi pi-check-circle" aria-hidden="true"></i>Recebido
                            </span>
                            @if (g.etapas.retorno.acao) {
                              <span class="docs__detalhe">{{ rotuloAcao(g.etapas.retorno.acao) }}</span>
                            } @else if (g.etapas.retorno.status) {
                              <span class="docs__detalhe">{{ g.etapas.retorno.status }}</span>
                            }
                          } @else if (g.etapas.retorno.situacao === 'nao_chegou') {
                            <span class="otz-tag otz-tag--erro otz-tag--pequena">
                              <i class="pi pi-clock" aria-hidden="true"></i>Não chegou em {{ prazoTeste }} s
                            </span>
                          } @else {
                            <span class="otz-tag otz-tag--neutra otz-tag--pequena">Não se aplica</span>
                          }
                        </td>
                      </tr>
                      <tr>
                        <th scope="row">Tempo</th>
                        <td class="otz-num">{{ tempoTexto(g.duracao_ms) }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </div>
            }
            @if (integracao.resultado(); as r) {
              <div class="docs__bloco" data-resultado-teste>
                @if (r.ok) {
                  <div class="otz-mensagem otz-mensagem--sucesso" role="status">
                    <i class="pi pi-check-circle" aria-hidden="true"></i><span>O endpoint respondeu dentro do contrato.</span>
                  </div>
                } @else {
                  <div class="otz-mensagem otz-mensagem--erro" role="status">
                    <i class="pi pi-times-circle" aria-hidden="true"></i><span>O teste falhou.</span>
                  </div>
                }
                <div class="otz-tabela-rolagem docs__rolagem">
                  <table class="otz-tabela otz-tabela--compacta" aria-label="Resultado do teste">
                    <tbody>
                      <tr>
                        <th scope="row">Status HTTP</th>
                        <td class="otz-num">{{ r.http_status ?? '-' }}</td>
                      </tr>
                      <tr>
                        <th scope="row">Tempo</th>
                        <td class="otz-num">{{ tempoTexto(r.duracao_ms) }}</td>
                      </tr>
                      @if (r.acao) {
                        <tr>
                          <th scope="row">Ação</th>
                          <td>{{ rotuloAcao(r.acao) }}</td>
                        </tr>
                      }
                      @if (r.motivo) {
                        <tr>
                          <th scope="row">Motivo</th>
                          <td class="docs__quebra">{{ r.motivo }}</td>
                        </tr>
                      }
                      @if (r.erro) {
                        <tr>
                          <th scope="row">Erro</th>
                          <td class="docs__quebra">{{ r.erro }}</td>
                        </tr>
                      }
                      @if (r.mensagens?.length) {
                        <tr>
                          <th scope="row">Mensagens sugeridas</th>
                          <td>
                            <ol class="docs__mensagens">
                              @for (m of r.mensagens; track $index) {
                                <li>{{ m }}</li>
                              }
                            </ol>
                          </td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              </div>
            }
          </div>
        </section>
      }

      @if (empresa()) {
        <section class="otz-card" aria-labelledby="integracao-erros">
          <div class="otz-secao__cabecalho">
            <h2 class="otz-secao__titulo" id="integracao-erros">Últimos erros</h2>
            @if (erros().length) {
              <div class="otz-secao__contadores">
                <span class="otz-tag otz-tag--erro">
                  <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>{{ contagemErros() }}
                </span>
              </div>
            }
          </div>
          @if (erros().length) {
            <div class="otz-tabela-rolagem docs__rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-labelledby="integracao-erros">
                <thead>
                  <tr>
                    <th scope="col">Data</th>
                    <th scope="col">Modo</th>
                    <th scope="col" class="otz-num">Status HTTP</th>
                    <th scope="col" class="otz-num">Duração</th>
                    @if (gateway()) {
                      <th scope="col">Recibo</th>
                    }
                    <th scope="col">Erro</th>
                  </tr>
                </thead>
                <tbody>
                  @for (e of erros(); track e.pedido_id) {
                    <tr>
                      <td class="otz-num docs__sem-quebra">{{ e.em ? (e.em | date: 'dd/MM/yyyy HH:mm:ss') : '-' }}</td>
                      <td>{{ rotuloModo(e.modo) }}</td>
                      <td class="otz-num">{{ e.http_status ?? '-' }}</td>
                      <td class="otz-num docs__sem-quebra">{{ tempoTexto(e.duracao_ms) }}</td>
                      @if (gateway()) {
                        <td class="docs__palavra">{{ e.gateway_status ?? '-' }}</td>
                      }
                      <td class="docs__palavra docs__erro">{{ rotuloErro(e.erro) }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          } @else {
            <div class="otz-estado">
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
              <p class="otz-estado__titulo">Nenhum erro recente</p>
              <p class="otz-estado__texto">Quando uma chamada ao sistema da empresa falhar, ela aparece aqui.</p>
            </div>
          }
        </section>
      }

      <section class="otz-card" aria-labelledby="integracao-contrato">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="integracao-contrato" tabindex="-1">Contrato</h2>
        </div>
        @if (integracao.carregandoContrato()) {
          <div class="otz-estado" aria-busy="true">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
            <p class="otz-estado__titulo">Carregando o contrato</p>
            <span class="otz-esqueleto otz-esqueleto--titulo"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto"></span>
            <span class="otz-esqueleto otz-esqueleto--bloco"></span>
          </div>
        } @else if (integracao.erroContrato(); as mensagem) {
          <div class="otz-estado" role="alert">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
            <p class="otz-estado__titulo">Não conseguimos carregar o contrato</p>
            <p class="otz-estado__texto docs__texto">{{ mensagem }}</p>
            <button class="otz-botao otz-botao--secundario" type="button" (click)="tentarContrato()">
              Tentar de novo
            </button>
          </div>
        } @else if (vazio(integracao.contrato())) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">O contrato está vazio</p>
            <p class="otz-estado__texto">Avise quem cuida do servidor.</p>
          </div>
        } @else {
          <app-docs-markdown [texto]="integracao.contrato()" (ready)="aoRenderizar(false)" />
        }
      </section>
    </ng-template>
  `,
})
export class DocsPage {
  protected readonly glossario = GLOSSARIO;
  private readonly http = inject(HttpClient);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly elemento = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly euService = inject(EuService);
  private readonly rota = inject(ActivatedRoute);
  private readonly fragmento = toSignal(this.rota.fragment, { initialValue: null });
  private readonly abaPedida = toSignal(this.rota.queryParamMap.pipe(map((q) => q.get('aba'))), {
    initialValue: null,
  });
  protected readonly integracao = inject(IntegracaoService);
  protected readonly assistente = inject(AssistenteService);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly texto = signal('');
  protected readonly sumario = computed(() => titulosDoGuia(this.texto()));
  protected readonly carregando = signal(true);
  protected readonly erro = signal<string | null>(null);

  protected readonly duracaoTexto = duracao;
  protected readonly tempoTexto = tempo;
  protected readonly prazoTeste = PRAZO_TESTE_INTEGRACAO_S;
  protected readonly limitePergunta = LIMITE_PERGUNTA_ASSISTENTE;
  protected readonly textoNaoConfigurada = TEXTO_NAO_CONFIGURADA;
  protected readonly pergunta = signal('');

  private statusService: StatusService | null | undefined;

  // O perfil vem do /api/eu; o administrador recém-logado ainda não tem, e aí vale o /api/status
  // (o Shell já o consulta). Sem o /api/eu, nada de aba: a tela fica como antes.
  private readonly perfil = computed<PerfilInstalacao | null>(() => {
    const eu = this.euService.eu();
    if (!eu) return null;
    return eu.perfil ?? this.perfilDoStatus();
  });

  // Spec 42: a aba Pergunte à IA tem a função própria; cada aba aparece para quem tem a sua
  protected readonly podeIntegracao = computed(
    () => this.perfil() === 'ATENDIMENTO' && this.euService.pode('atendimento_integracao'),
  );
  protected readonly podeAssistente = computed(
    () => this.perfil() === 'ATENDIMENTO' && this.euService.pode('atendimento_assistente'),
  );
  protected readonly comAbas = computed(() => this.podeIntegracao() || this.podeAssistente());
  protected readonly aba = computed<AbaDocs>(() => {
    const pedida = this.abaPedida();
    if (pedida === 'integracao' && this.podeIntegracao()) return 'integracao';
    if (pedida === 'assistente' && this.podeAssistente()) return 'assistente';
    return 'guia';
  });
  private readonly abasVisiveis = computed<AbaDocs[]>(() => [
    'guia',
    ...(this.podeIntegracao() ? (['integracao'] as const) : []),
    ...(this.podeAssistente() ? (['assistente'] as const) : []),
  ]);
  protected readonly situacao = this.integracao.situacao;
  protected readonly empresa = computed(() => this.situacao()?.provedor === 'empresa');
  // Spec 28: o transporte novo do sistema da empresa (o contrato da aba é sempre o v2)
  protected readonly gateway = computed(() => this.situacao()?.modo_integracao === 'gateway');
  protected readonly descartados = computed(() => {
    const lista = this.situacao()?.retornos_descartados;
    return Array.isArray(lista) ? lista : [];
  });
  protected readonly podeTestar = computed(() => this.euService.podeEditar('atendimento_integracao'));
  protected readonly erros = computed(() => {
    const erros = this.situacao()?.erros;
    return Array.isArray(erros) ? erros : [];
  });
  protected readonly contagemErros = computed(() => {
    const n = this.erros().length;
    return n === 1 ? '1 erro' : `${n} erros`;
  });

  private integracaoCarregada = false;
  private assistenteCarregada = false;
  private aguardandoTeste = false;

  constructor() {
    this.carregar();
    // A aba Integração só pede os dados quando é aberta, uma vez por visita à tela
    effect(() => {
      if (this.aba() !== 'integracao' || this.integracaoCarregada) return;
      this.integracaoCarregada = true;
      untracked(() => this.integracao.carregar());
    });
    // Idem a aba Pergunte à IA: a situação e os fios anteriores, uma vez por visita
    effect(() => {
      if (this.aba() !== 'assistente' || this.assistenteCarregada) return;
      this.assistenteCarregada = true;
      untracked(() => this.assistente.carregar());
    });
    // O botão de testar fica desabilitado em voo e perde o foco: ele volta ao terminar.
    effect(() => {
      if (this.integracao.testando() || !this.aguardandoTeste) return;
      this.aguardandoTeste = false;
      untracked(() => this.focar('[data-acao="testar"]'));
    });
  }

  private perfilDoStatus(): PerfilInstalacao | null {
    if (this.statusService === undefined) {
      try {
        this.statusService = this.injector.get(StatusService);
      } catch {
        this.statusService = null;
      }
    }
    return this.statusService ? perfilDoStatus(this.statusService.status()) : null;
  }

  protected vazio(texto: string | null | undefined): boolean {
    return !texto || texto.trim() === '';
  }

  protected rotuloAcao(acao: string): string {
    return rotuloDe(ROTULO_ACAO, acao);
  }

  protected rotuloModo(modo: string): string {
    return rotuloDe(ROTULO_MODO, modo);
  }

  protected rotuloErro(erro: string): string {
    return rotuloDe(ROTULO_ERRO_PEDIDO, erro);
  }

  protected rotuloDescarte(codigo: string): string {
    return rotuloDe(ROTULO_DESCARTE, codigo);
  }

  protected baseGateway(url: string | null | undefined): string {
    return (url ?? '').replace(/\/integracao$/, '') || '-';
  }

  protected definicoes(s: SituacaoIntegracao): { chave: string; rotulo: string; definido: boolean }[] {
    return [
      { chave: 'client_id', rotulo: 'Client id', definido: !!s.client_id_definido },
      { chave: 'client_secret', rotulo: 'Client secret', definido: !!s.client_secret_definido },
      { chave: 'chave', rotulo: 'Chave AES', definido: !!s.chave_definida },
    ];
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLSelectElement).value;
  }

  // Spec 40, D13: rola até o título, leva o foco a ele e grava o #âncora na URL
  protected irParaTitulo(evento: Event, id: string): void {
    evento.preventDefault();
    if (!id) return;
    const alvo = this.elemento.nativeElement.querySelector<HTMLElement>(`.docs__markdown [id="${id}"]`);
    if (!alvo) return;
    alvo.tabIndex = -1;
    alvo.scrollIntoView?.({ block: 'start' });
    alvo.focus({ preventScroll: true });
    void this.router.navigate([], { relativeTo: this.rota, fragment: id, queryParamsHandling: 'preserve', replaceUrl: true });
  }

  protected irPara(aba: AbaDocs): void {
    void this.router.navigate([], {
      relativeTo: this.rota,
      queryParams: { aba: aba === 'guia' ? null : aba },
    });
  }

  // Setas, Home e End trocam de aba e levam o foco à aba nova (padrão de abas do WAI-ARIA).
  protected teclaNasAbas(evento: KeyboardEvent): void {
    const abas = this.abasVisiveis();
    const atual = abas.indexOf(this.aba());
    let nova: number;
    if (evento.key === 'ArrowRight') nova = (atual + 1) % abas.length;
    else if (evento.key === 'ArrowLeft') nova = (atual - 1 + abas.length) % abas.length;
    else if (evento.key === 'Home') nova = 0;
    else if (evento.key === 'End') nova = abas.length - 1;
    else return;
    evento.preventDefault();
    const aba = abas[nova];
    this.elemento.nativeElement.querySelector<HTMLElement>(`#docs-aba-${aba}`)?.focus();
    if (aba !== this.aba()) this.irPara(aba);
  }

  protected testar(): void {
    if (this.integracao.testando()) return;
    this.aguardandoTeste = true;
    this.integracao.testar();
  }

  protected tentarGuia(): void {
    this.carregar();
    this.focar('#docs-titulo');
  }

  protected tentarSituacao(): void {
    this.integracao.carregarSituacao();
    this.focar('#integracao-situacao');
  }

  protected tentarAssistente(): void {
    this.assistente.carregarSituacao();
    this.focar('#assistente-titulo');
  }

  protected tokensDoMes(total: number): string {
    return total.toLocaleString('pt-BR');
  }

  protected argumentosTexto(argumentos: Record<string, unknown> | null | undefined): string {
    return Object.entries(argumentos ?? {})
      .map(([chave, valor]) => `${chave}=${typeof valor === 'object' ? JSON.stringify(valor) : String(valor)}`)
      .join(', ');
  }

  protected digitou(evento: Event): void {
    this.pergunta.set((evento.target as HTMLTextAreaElement).value);
  }

  // Enter envia e Shift+Enter quebra a linha
  protected teclaNaPergunta(evento: KeyboardEvent): void {
    if (evento.key !== 'Enter' || evento.shiftKey || evento.isComposing) return;
    evento.preventDefault();
    this.perguntar();
  }

  protected perguntar(evento?: Event): void {
    evento?.preventDefault();
    const texto = this.pergunta().trim();
    if (!texto || this.assistente.perguntando()) return;
    this.assistente.perguntar(texto, () => this.pergunta.set(''));
  }

  protected novaConversa(): void {
    this.assistente.novaConversa();
    this.focar('#assistente-pergunta');
  }

  protected tentarContrato(): void {
    this.integracao.carregarContrato();
    this.focar('#integracao-contrato');
  }

  // Ids nos títulos do markdown (só dentro dele: o h1 e os h2 da página não mudam); a rolagem até o
  // #âncora é só da aba Guia
  protected aoRenderizar(rolar = true): void {
    const titulos = this.elemento.nativeElement.querySelectorAll<HTMLElement>(
      '.docs__markdown h1, .docs__markdown h2, .docs__markdown h3, .docs__markdown h4',
    );
    for (const t of Array.from(titulos)) {
      if (!t.id) t.id = ancoraDoTitulo(t.textContent ?? '');
    }
    const fragmento = this.fragmento();
    const alvo = rolar && fragmento ? Array.from(titulos).find((t) => t.id === fragmento) : undefined;
    if (!alvo) return;
    alvo.tabIndex = -1;
    // jsdom não tem scrollIntoView
    alvo.scrollIntoView?.({ block: 'start' });
    alvo.focus({ preventScroll: true });
  }

  carregar(): void {
    this.carregando.set(true);
    this.erro.set(null);
    this.http
      .get('/api/docs', { responseType: 'text' })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (texto) => {
          this.texto.set(texto);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          this.erro.set(erroDeTexto(e, 'Não foi possível carregar o guia. Confira se o servidor está no ar'));
          this.carregando.set(false);
        },
      });
  }

  private focar(seletor: string): void {
    if (this.destroyRef.destroyed) return;
    afterNextRender(
      { write: () => this.elemento.nativeElement.querySelector<HTMLElement>(seletor)?.focus() },
      { injector: this.injector },
    );
  }
}
