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
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription, interval } from 'rxjs';
import {
  DetalheAtendimento,
  EstadoAtendimento,
  EventoAtendimento,
  Mensagem,
  MensagemAtendimento,
  PedidoReal,
} from '../core/api';
import { idDaRota } from '../conversas/conversas.service';
import { montarLinhaDoTempo } from '../conversas/memoria/linha-do-tempo';
import { EuService } from '../core/eu.service';
import { Avisos } from '../shared/avisos';
import { mensagemErro } from '../shared/erro';
import { contatoLegivel } from '../shared/telefone';
import {
  AtendimentoService,
  INTERVALO_ATENDIMENTO_MS,
  LIMITE_MENSAGEM_PAINEL,
  ROTULO_ESTADO,
} from './atendimento.service';
import { SeloEstado } from './selo-estado';
import { CONTEXTO_DA_FICHA } from './contexto-da-ficha';
import { Ajuda } from '../shared/ajuda/ajuda';
import { Apoio } from '../shared/ajuda/apoio';
import { AtualizacaoComponent } from '../shared/atualizacao';
import { apararComoServidor, caracteres } from '../shared/aparar';
import { BolhaMensagem, ImagemDaBolha } from './bolha/bolha-mensagem';
import { Confirmacao } from '../shared/confirmacao';
import { ROTULO_DESCARTE_RESPOSTA, rotuloDoCodigo } from './rotulos-pedido';
import { descricaoDoEventoDaAgenda } from '../shared/evento-da-agenda';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

const ORIGENS: Record<string, string> = {
  atendente_mensagem: 'mensagem do colaborador',
  painel_mensagem: 'mensagem pelo painel',
  painel: 'pelo painel',
  bloqueio: 'bloqueio do contato',
  timeout: 'tempo esgotado',
  comando: 'comando do colaborador',
  ia: 'pela IA',
  sistema: 'pelo sistema',
};

// Motivo nos dados do evento que não vem da empresa (o da empresa aparece como veio): as
// transferências automáticas da spec 07, com o mesmo texto do aviso à equipe.
export const MOTIVOS_DO_SISTEMA: Record<string, string> = {
  limite_hora: 'limite de respostas por hora',
  erro_ia: 'falhas seguidas do sistema da empresa',
  muitos_turnos: 'muitas respostas automáticas seguidas',
  sem_telefone: 'cliente sem telefone identificado',
  // Spec 12, só com a IA na nuvem
  limite_custo: 'limite de custo do dia',
  // Spec 28, só no gateway da empresa: recibo sem associação ou com problema de cadastro
  nao_associado: 'colaborador ou cliente não associado no sistema da empresa',
  falha_cadastro: 'problema de cadastro no sistema da empresa',
};

// O código vira texto só quando a transferência foi do sistema: o motivo da empresa é livre e
// aparece como veio, mesmo igual a um código.
export function motivoLegivel(motivo: string, origem: string): string {
  return origem === 'sistema' ? (MOTIVOS_DO_SISTEMA[motivo] ?? motivo) : motivo;
}

// A transferência atual foi automática: a última passagem para o colaborador veio do sistema.
export function transferidaPeloSistema(eventos: EventoAtendimento[]): boolean {
  const ultima = [...eventos].reverse().find((ev) => ev.tipo === 'estado_alterado' && ev.para === 'humano');
  return ultima?.origem === 'sistema';
}

export interface TransferenciaPorMotivo {
  motivo: string;
  vezes: number;
}

// As passagens para o colaborador pela empresa ou pelo sistema, agrupadas pelo motivo (a mais
// frequente primeiro).
export function transferenciasPorMotivo(eventos: EventoAtendimento[]): TransferenciaPorMotivo[] {
  const contagem = new Map<string, number>();
  for (const ev of eventos) {
    if (ev.tipo !== 'estado_alterado' || ev.para !== 'humano' || (ev.origem !== 'ia' && ev.origem !== 'sistema')) {
      continue;
    }
    const bruto = typeof ev.dados?.['motivo'] === 'string' ? ev.dados['motivo'] : '';
    const motivo = motivoLegivel(bruto, ev.origem) || '(sem motivo)';
    contagem.set(motivo, (contagem.get(motivo) ?? 0) + 1);
  }
  return [...contagem].map(([motivo, vezes]) => ({ motivo, vezes })).sort((a, b) => b.vezes - a.vezes);
}

export const ROTULO_ACAO: Record<NonNullable<PedidoReal['acao']>, string> = {
  responder: 'Responder',
  nao_responder: 'Não responder',
  transferir: 'Transferir',
};

const TIPOS_DE_EVENTO: Record<string, string> = {
  estado_alterado: 'Estado alterado',
  aviso_equipe: 'Realerta à equipe no grupo interno',
  avisos_retomados: 'Realertas recomeçam a contar (o bot ficou fora do ar)',
  bloqueado: 'Contato bloqueado',
  desbloqueado: 'Contato desbloqueado',
  envio_em_massa: 'Mensagem de um envio em massa',
};

// O detalhe vem sem jid/conteudo cru: vira a Mensagem da linha do tempo da aba Mensagens.
function comoMensagem(m: MensagemAtendimento): Mensagem {
  return {
    id: m.id,
    jid: '',
    papel: m.papel,
    autor_jid: null,
    autor_nome: m.autor_nome,
    conteudo: m.texto,
    criado_em: m.criado_em,
    tipo: m.tipo,
    autor: null,
    texto: m.texto,
  };
}

// Spec 31: folga de uma linha para considerar o histórico "no fim".
export const FOLGA_FIM_PX = 24;

// Spec 25: no máximo tantas imagens abertas ao mesmo tempo (cada uma é um objectURL); a mais antiga é revogada.
export const MAXIMO_IMAGENS_ABERTAS = 20;

interface ImagemAberta {
  estado: 'carregando' | 'pronta' | 'erro';
  url: string | null;
}

type AbaDetalhe = 'situacao' | 'eventos' | 'ia';

interface FeedbackEnvio {
  tom: 'erro' | 'alerta';
  texto: string;
}

// Situação de cada resposta da IA, como tag com ícone e texto (nunca só a cor).
interface SituacaoPedido {
  rotulo: string;
  classe: string;
  icone: string;
}

@Component({
  selector: 'app-atendimento-conversa-page',
  imports: [DatePipe, RouterLink, SeloEstado, Ajuda, Apoio, BolhaMensagem, AtualizacaoComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./atendimento-conversa.page.css', './atendimento-conversa-abas.css', './atendimento-conversa-compacta.css'],
  template: `
    @if (idInvalido()) {
      <section class="otz-card" aria-label="Conversa">
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar a conversa</p>
          <p class="otz-estado__texto">{{ erro() }}</p>
          <a class="otz-botao otz-botao--secundario" [routerLink]="baseDaLista()">
            <i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar à lista
          </a>
        </div>
      </section>
    } @else if (carregando() && !detalhe()) {
      <section class="otz-card" aria-label="Conversa">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando conversa</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (erro() && !detalhe()) {
      <section class="otz-card" aria-label="Conversa">
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar a conversa</p>
          <p class="otz-estado__texto">{{ erro() }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="carregar()">Tentar de novo</button>
        </div>
      </section>
    } @else if (detalhe(); as d) {
      <header class="otz-cabecalho-pagina">
        <div class="atendimento-conversa__titulos">
          <h2 class="otz-cabecalho-pagina__titulo atendimento-conversa__nome">
            @if (d.nome) {
              {{ d.nome }}
            } @else {
              Sem nome
            }
          </h2>
          <p class="otz-cabecalho-pagina__subtitulo atendimento-conversa__subtitulo">
            <span class="atendimento-conversa__contato" [title]="d.jid">{{ contato(d.jid) }}</span>
            · Número:
            @if (podeConfigurar()) {
              <a [routerLink]="['/numeros', d.numero_id]">{{ d.numero_apelido }}</a>
            } @else {
              <span>{{ d.numero_apelido }}</span>
            }
          </p>
          <app-atualizacao class="atendimento-conversa__atualizacao" [atualizadoEm]="atualizadoEm()" [falhaDesde]="falhaDesde()" />
        </div>
        <div class="otz-cabecalho-pagina__acoes">
          <a class="otz-botao otz-botao--secundario atendimento-conversa__voltar" [routerLink]="baseDaLista()" data-voltar-lista>
            <i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar à lista
          </a>
          <button
            class="otz-botao otz-botao--secundario atendimento-conversa__detalhes"
            type="button"
            data-detalhes
            aria-controls="atendimento-conversa-lateral"
            [attr.aria-expanded]="detalhesAbertos()"
            (click)="detalhesAbertos.set(!detalhesAbertos())"
          >
            <i class="pi pi-list" aria-hidden="true"></i>Detalhes
          </button>
        </div>
      </header>

      <div class="atendimento-conversa__corpo">
        <div class="atendimento-conversa__principal">
      <section class="otz-card atendimento-conversa__historico" aria-labelledby="atendimento-conversa-historico">
        <div class="otz-sr-only">
          <h3 class="otz-secao__titulo" id="atendimento-conversa-historico">Histórico</h3>
        </div>
        @if (!itens().length) {
          <div class="otz-estado">
            <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
            <p class="otz-estado__titulo">Nenhuma mensagem ainda</p>
            <p class="otz-estado__texto">
              As mensagens desta conversa aparecem aqui assim que o cliente ou o colaborador escrever.
            </p>
          </div>
        } @else {
          <ol #historico class="atendimento-conversa__mensagens" aria-label="Mensagens">
            @if (temAnteriores()) {
              <li class="atendimento-conversa__anteriores">
                @if (erroAnteriores(); as e) {
                  <span class="otz-estado__texto" role="alert">{{ e }}</span>
                }
                <button
                  id="atendimento-carregar-anteriores"
                  class="otz-botao otz-botao--secundario"
                  type="button"
                  [attr.aria-busy]="carregandoAnteriores()"
                  (click)="carregarAnteriores(d)"
                >
                  {{ carregandoAnteriores() ? 'Carregando…' : erroAnteriores() ? 'Tentar de novo' : 'Carregar anteriores' }}
                </button>
              </li>
            } @else {
              <li id="atendimento-inicio" class="atendimento-conversa__anteriores" tabindex="-1">
                <span class="otz-tag otz-tag--neutra otz-tag--pequena">Início da conversa</span>
              </li>
            }
            @for (item of itens(); track item.mensagem.id) {
              <li class="atendimento-conversa__mensagem" [attr.data-lado]="item.lado">
                @if (item.separador) {
                  <div class="atendimento-conversa__dia">
                    <span class="otz-tag otz-tag--neutra otz-tag--pequena">{{ item.separador }}</span>
                  </div>
                }
                <app-bolha-mensagem
                  [item]="item"
                  [autorNome]="item.mensagem.autor_nome"
                  [imagem]="imagensDaBolha().get(item.mensagem.id) ?? null"
                  [peloPainel]="pelosPainel().has(item.mensagem.id)"
                  (verImagem)="verImagem(d, item.mensagem.id)"
                />
                @if (pedidoDaMensagem().get(item.mensagem.id); as pid) {
                  <button
                    class="otz-botao otz-botao--secundario atendimento-conversa__por-que"
                    type="button"
                    data-por-que
                    (click)="verResposta(pid)"
                  >
                    Por que respondeu assim
                  </button>
                }
              </li>
            }
          </ol>
        }
        @if (podeEnviar()) {
          <form class="atendimento-conversa__envio" (submit)="$event.preventDefault(); enviar(d)">
            <div class="otz-campo" [class.otz-campo--invalido]="tamanhoTexto(texto()) > limiteMensagem">
              <label class="otz-campo__rotulo" for="atendimento-envio-texto">Mensagem</label>
              @if (d.estado === 'ia') {
                <p class="atendimento-conversa__nota-envio" data-envio-aviso-ia>
                  Ao enviar, a IA para de responder nesta conversa
                </p>
              }
              <textarea
                id="atendimento-envio-texto"
                class="otz-campo__controle atendimento-conversa__envio-texto"
                rows="2"
                [value]="texto()"
                [readOnly]="enviando()"
                aria-describedby="atendimento-envio-apoio atendimento-envio-contador"
                (input)="digitar($any($event.target).value)"
                (keydown.control.enter)="enviar(d)"
                (keydown.meta.enter)="enviar(d)"
              ></textarea>
              <div class="atendimento-conversa__envio-rodape">
                <app-apoio id="atendimento-envio-apoio" chave="atendimento.envio.apoio" />
                <span id="atendimento-envio-contador" class="atendimento-conversa__envio-contador">
                  {{ tamanhoTexto(texto()) }}/{{ limiteMensagem }}
                </span>
              </div>
            </div>
            @if (feedback(); as f) {
              <div
                [class]="'otz-mensagem otz-mensagem--' + f.tom"
                [attr.role]="f.tom === 'erro' ? 'alert' : 'status'"
                data-envio-feedback
              >
                <i class="pi" [class]="f.tom === 'erro' ? 'pi-times-circle' : 'pi-exclamation-triangle'" aria-hidden="true"></i>
                <span>{{ f.texto }}</span>
              </div>
            }
            <div class="atendimento-conversa__envio-acoes">
              <button class="otz-botao" type="submit" [disabled]="enviando() || !textoValido()">
                <i class="pi" [class]="enviando() ? 'pi-spinner' : 'pi-send'" aria-hidden="true"></i>
                {{ enviando() ? 'Enviando…' : 'Enviar' }}
              </button>
            </div>
          </form>
        }
      </section>

        </div>
      <aside id="atendimento-conversa-lateral" class="atendimento-conversa__lateral" [class.atendimento-conversa__lateral--aberta]="detalhesAbertos()" aria-label="Detalhes da conversa">
        <div class="otz-card">
          <div class="otz-abas" role="tablist" aria-label="Detalhes da conversa" (keydown)="teclaNasAbas($event)">
            @for (a of abas; track a.id) {
              <button
                class="otz-abas__aba"
                type="button"
                role="tab"
                [id]="'atendimento-aba-' + a.id"
                [attr.data-aba]="a.id"
                [attr.aria-selected]="aba() === a.id"
                [attr.aria-controls]="'atendimento-painel-' + a.id"
                [attr.tabindex]="aba() === a.id ? 0 : -1"
                (click)="aba.set(a.id)"
              >
                {{ a.rotulo }}
              </button>
            }
          </div>
          <div role="tabpanel" id="atendimento-painel-situacao" aria-labelledby="atendimento-aba-situacao" class="atendimento-conversa__painel" [hidden]="aba() !== 'situacao'">
      <section aria-labelledby="atendimento-conversa-situacao">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="atendimento-conversa-situacao">Situação</h3>
          <div class="otz-secao__contadores">
            <app-selo-estado [estado]="d.estado" [pequena]="false" />
            @if (d.estado === 'humano' && d.aguardando_humano_desde) {
              <span class="otz-tag otz-tag--externo" data-aguardando>
                <i class="pi pi-clock" aria-hidden="true"></i>Esperando a equipe
              </span>
            }
            @if (d.bloqueado) {
              <span class="otz-tag otz-tag--erro" data-bloqueado>
                <i class="pi pi-ban" aria-hidden="true"></i>Contato bloqueado
              </span>
            }
          </div>
        </div>
        @if (d.estado === 'humano' && d.aguardando_humano_desde) {
          <div id="aguardando-humano" class="otz-mensagem otz-mensagem--alerta" role="status">
            <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
            <span>
              Cliente aguardando um colaborador desde
              <time [attr.datetime]="d.aguardando_humano_desde">{{ d.aguardando_humano_desde | date: 'dd/MM HH:mm' }}</time>.
              @if (d.motivo_transferencia; as m) {
                @if (peloSistema()) {
                  Transferida pelo sistema: {{ motivoLegivel(m, 'sistema') }}.
                } @else {
                  Motivo da empresa: {{ m }}
                }
              }
            </span>
          </div>
        }
        <div class="otz-secao__acoes atendimento-conversa__acoes">
          @if (!podeMudarEstado() && !podeBloquear() && !podeApagar()) {
            <!-- Spec 13: só ver, sem as ações -->
            <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
          }
          @if (podeMudarEstado()) {
            <!-- Spec 37, D9: dois verbos fixos; Silenciar fica em "Mais ações" -->
            @if (d.estado !== 'humano') {
              <span class="atendimento-conversa__acao">
                <button
                  class="otz-botao"
                  type="button"
                  data-acao="assumir"
                  [disabled]="ocupado() || d.bloqueado"
                  [title]="d.bloqueado ? 'Desbloqueie o contato antes' : ''"
                  (click)="mudarEstado(d, 'humano')"
                >
                  <i class="pi pi-user" aria-hidden="true"></i>Assumir conversa
                </button>
              </span>
            }
            @if (d.estado !== 'ia') {
              <span class="atendimento-conversa__acao atendimento-conversa__acao--texto">
                <button
                  class="otz-botao"
                  type="button"
                  data-acao="devolver"
                  [disabled]="ocupado() || d.bloqueado"
                  [title]="d.bloqueado ? 'Desbloqueie o contato antes' : ''"
                  (click)="mudarEstado(d, 'ia')"
                >
                  <i class="pi pi-sparkles" aria-hidden="true"></i>Devolver à IA
                </button>
                <small class="atendimento-conversa__explica" data-explica-devolver>
                  A IA volta a responder a próxima mensagem do cliente; nada é enviado agora.
                </small>
              </span>
            }
            @if (d.estado !== 'silenciada') {
              <details #mais class="atendimento-conversa__mais">
                <summary class="otz-botao otz-botao--secundario">Mais ações</summary>
                <span class="atendimento-conversa__acao">
                  <button
                    class="otz-botao otz-botao--secundario"
                    type="button"
                    data-acao="silenciar"
                    [disabled]="ocupado()"
                    (click)="mais.removeAttribute('open'); silenciar(d)"
                  >
                    <i class="pi pi-volume-off" aria-hidden="true"></i>Silenciar
                  </button>
                  <app-ajuda chave="atendimento.silenciar" />
                </span>
              </details>
            }
          }
        </div>
      </section>

      @if (podeBloquear() || podeApagar() || podeVerTecnica()) {
        <div class="atendimento-conversa__mais-acoes" aria-labelledby="titulo-mais-acoes" role="group">
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="titulo-mais-acoes">Mais ações</h3>
          </div>
          <div class="otz-secao__acoes">
            @if (podeVerTecnica()) {
              <!-- Spec 40, D6: a ponte para Conversas (técnico), só para quem tem a permissão -->
              <a
                class="otz-botao otz-botao--secundario"
                data-ver-tecnica
                [routerLink]="['/conversas', d.conversa_id]"
              >
                <i class="pi pi-wrench" aria-hidden="true"></i>Ver na visão técnica
              </a>
            }
            @if (podeBloquear()) {
            <span class="atendimento-conversa__acao">
              <button
                class="otz-botao otz-botao--secundario"
                type="button"
                [disabled]="ocupado()"
                (click)="d.bloqueado ? desbloquear(d) : bloquear(d)"
              >
                <i class="pi" [class]="d.bloqueado ? 'pi-lock-open' : 'pi-ban'" aria-hidden="true"></i>
                {{ d.bloqueado ? 'Desbloquear contato' : 'Bloquear contato' }}
              </button>
              <app-ajuda chave="atendimento.bloquear" />
            </span>
          }
          @if (podeApagar()) {
            <button
              class="otz-botao otz-botao--secundario"
              type="button"
              [disabled]="ocupado()"
              title="Pedido do cliente (LGPD): apaga o que o bot guarda dele neste número"
              (click)="apagarDados(d)"
            >
              <i class="pi pi-trash" aria-hidden="true"></i>Apagar dados do cliente
            </button>
          }
          </div>
        </div>
      }
          </div>
          <div role="tabpanel" id="atendimento-painel-eventos" aria-labelledby="atendimento-aba-eventos" class="atendimento-conversa__painel" [hidden]="aba() !== 'eventos'">
      <div class="atendimento-conversa__grade">
        @if (transferencias().length) {
          <section class="otz-card" aria-labelledby="atendimento-conversa-transferencias">
            <div class="otz-secao__cabecalho">
              <h3 class="otz-secao__titulo" id="atendimento-conversa-transferencias">
                Transferências para o colaborador
              </h3>
            </div>
            <div class="otz-tabela-rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-label="Transferências por motivo">
                <thead>
                  <tr>
                    <th scope="col">Motivo</th>
                    <th scope="col" class="otz-num">Vezes</th>
                  </tr>
                </thead>
                <tbody>
                  @for (t of transferencias(); track t.motivo) {
                    <tr>
                      <td class="atendimento-conversa__texto">{{ t.motivo }}</td>
                      <td class="otz-num">{{ t.vezes }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          </section>
        }

        <section class="otz-card" aria-labelledby="atendimento-conversa-eventos">
          <div class="otz-secao__cabecalho">
            <h3 class="otz-secao__titulo" id="atendimento-conversa-eventos">Eventos</h3>
          </div>
          @if (!d.eventos.length) {
            <div class="otz-estado">
              <p class="otz-estado__texto">Nenhuma mudança de estado ainda.</p>
            </div>
          } @else {
            <div class="otz-tabela-rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-label="Eventos">
                <thead>
                  <tr>
                    <th scope="col">Quando</th>
                    <th scope="col">Evento</th>
                  </tr>
                </thead>
                <tbody>
                  @for (ev of d.eventos; track ev.id) {
                    <tr>
                      <td class="atendimento-conversa__quando">
                        <time [attr.datetime]="ev.criado_em">{{ ev.criado_em | date: 'dd/MM HH:mm' }}</time>
                      </td>
                      <td class="atendimento-conversa__texto">{{ descreverEvento(ev) }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </section>
      </div>

          </div>
          <div role="tabpanel" id="atendimento-painel-ia" aria-labelledby="atendimento-aba-ia" class="atendimento-conversa__painel" [hidden]="aba() !== 'ia'">
      <section aria-labelledby="atendimento-conversa-respostas">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="atendimento-conversa-respostas">Respostas da IA</h3>
        </div>
        @if (!(d.pedidos ?? []).length) {
          <div class="otz-estado">
            <p class="otz-estado__texto">A IA ainda não respondeu nesta conversa.</p>
          </div>
        } @else {
          <div class="otz-tabela-rolagem">
            <table class="otz-tabela otz-tabela--compacta" aria-label="Respostas da IA">
              <thead>
                <tr>
                  <th scope="col">Quando</th>
                  <th scope="col">Resumo</th>
                  <th scope="col">Mensagens</th>
                  <th scope="col">Motivo</th>
                  <th scope="col">Situação</th>
                </tr>
              </thead>
              <tbody>
                @for (p of d.pedidos; track p.id) {
                  <tr [attr.data-pedido]="p.id" [class.atendimento-conversa__destaque]="destacado() === p.id">
                    <td class="atendimento-conversa__quando">
                      <time [attr.datetime]="p.iniciado_em">{{ p.iniciado_em | date: 'dd/MM HH:mm' }}</time>
                    </td>
                    <td>{{ resumoPedido(p) }}</td>
                    <td class="atendimento-conversa__texto">
                      @if (p.acao === 'responder' && p.mensagens.length) {
                        <ul class="atendimento-conversa__pedido-mensagens">
                          @for (m of p.mensagens; track $index; let i = $index) {
                            <li [class.atendimento-conversa__nao-enviada]="i >= p.enviadas">
                              {{ m }}@if (i >= p.enviadas) {<span> (não enviada)</span>}
                            </li>
                          }
                        </ul>
                      } @else {
                        —
                      }
                    </td>
                    <td class="atendimento-conversa__texto">
                      @if (p.motivo && p.acao !== 'responder') {
                        {{ p.motivo }}
                      } @else {
                        —
                      }
                    </td>
                    <td>
                      <span class="otz-tag otz-tag--pequena" [class]="situacao(p).classe" data-situacao>
                        <i class="pi" [class]="situacao(p).icone" aria-hidden="true"></i>{{ situacao(p).rotulo }}
                      </span>
                      @if (p.http_status || p.descartada_motivo) {
                        <details class="atendimento-conversa__tecnico" data-detalhes-tecnicos>
                          <summary>Detalhes técnicos</summary>
                          @if (p.http_status) {
                            <span>HTTP {{ p.http_status }}</span>
                          }
                          @if (p.descartada_motivo) {
                            <span>Código: {{ p.descartada_motivo }}</span>
                          }
                        </details>
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      </section>

          </div>
        </div>
      </aside>
      </div>
    }
  `,
})
export class AtendimentoConversaPage {
  private readonly servico = inject(AtendimentoService);
  private readonly avisos = inject(Avisos);
  private readonly confirmacao = inject(Confirmacao);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  // Spec 39, D6: o botão "Responder" do Aguardando abre a conversa com ?foco=envio
  private focarEnvio = inject(ActivatedRoute, { optional: true })?.snapshot.queryParamMap.get('foco') === 'envio';
  // Spec 13: cada ação desta tela é de uma função; sem editar nela, o botão não aparece
  private readonly euService = inject(EuService);
  // Spec O, O4: na ficha do cliente (aba Conversas) a conversa é só de leitura: nenhuma ação que escreve, nenhum link para a instalação; a volta é para a lista da aba
  private readonly ficha = inject(CONTEXTO_DA_FICHA, { optional: true });
  protected readonly baseDaLista = computed(() => (this.ficha ? this.ficha.baseDasConversas() : ['/atendimento']));
  protected readonly podeMudarEstado = computed(() => !this.ficha && this.euService.podeEditar('atendimento_conversas'));
  protected readonly podeBloquear = computed(() => !this.ficha && this.euService.podeEditar('atendimento_bloqueios'));
  protected readonly podeApagar = computed(() => !this.ficha && this.euService.podeEditar('atendimento_exclusao'));
  protected readonly podeVerTecnica = computed(() => !this.ficha && this.euService.pode('conversas'));
  protected readonly podeEnviar = computed(() => !this.ficha && this.euService.podeEditar('atendimento_envio'));
  protected readonly podeConfigurar = computed(
    () => !this.ficha && (this.euService.pode('atendimento_config') || this.euService.pode('atendimento_bloqueios')),
  );

  // Parâmetro :id da rota (conversa.id).
  readonly id = input.required<number, unknown>({ transform: idDaRota });

  protected readonly detalhe = signal<DetalheAtendimento | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  // Spec 37, D2: última atualização do detalhe e, se a automática falhou com a conversa na tela, desde quando.
  protected readonly atualizadoEm = signal<Date | null>(null);
  protected readonly falhaDesde = signal<Date | null>(null);
  protected readonly ilustracoes = ILUSTRACOES;
  // idDaRota devolve NaN para o :id que não é inteiro positivo seguro: nenhum GET sai com ele.
  protected readonly idInvalido = computed(() => !Number.isSafeInteger(this.id()));
  // Spec 31: as páginas anteriores da visita e a união delas com o detalhe mais recente (por id).
  private readonly anteriores = signal<MensagemAtendimento[]>([]);
  private readonly inicioAlcancado = signal(false);
  protected readonly carregandoAnteriores = signal(false);
  protected readonly erroAnteriores = signal<string | null>(null);
  protected readonly mensagens = computed(() => {
    const porId = new Map<number, MensagemAtendimento>();
    for (const m of this.anteriores()) porId.set(m.id, m);
    for (const m of this.detalhe()?.mensagens ?? []) porId.set(m.id, m);
    return [...porId.values()].sort((a, b) => a.id - b.id);
  });
  protected readonly temAnteriores = computed(() =>
    this.inicioAlcancado() ? false : this.anteriores().length ? true : !!this.detalhe()?.mensagens_anteriores,
  );
  protected readonly itens = computed(() => montarLinhaDoTempo(this.mensagens().map(comoMensagem)));
  protected readonly contato = contatoLegivel;
  private readonly historico = viewChild<ElementRef<HTMLElement>>('historico');
  private readonly injector = inject(Injector);
  private forcarFim = false;
  protected readonly motivoLegivel = motivoLegivel;

  // Spec 39, D4: as três abas da lateral (a partir de 1024 px) e o botão "Detalhes" (abaixo disso).
  protected readonly abas: { id: AbaDetalhe; rotulo: string }[] = [
    { id: 'situacao', rotulo: 'Situação' },
    { id: 'eventos', rotulo: 'Transferências e eventos' },
    { id: 'ia', rotulo: 'Respostas da IA' },
  ];
  protected readonly aba = signal<AbaDetalhe>('situacao');
  protected readonly detalhesAbertos = signal(false);
  protected readonly destacado = signal<number | null>(null);
  // Spec 39, D5: a mensagem enviada pela IA só ganha o link quando a API traz o vínculo (pedido_id).
  protected readonly pedidoDaMensagem = computed(() => {
    const mapa = new Map<number, number>();
    for (const m of this.mensagens()) if (m.papel === 'assistant' && m.pedido_id != null) mapa.set(m.id, m.pedido_id);
    return mapa;
  });
  protected readonly peloSistema = computed(() => transferidaPeloSistema(this.detalhe()?.eventos ?? []));
  protected readonly transferencias = computed(() => transferenciasPorMotivo(this.detalhe()?.eventos ?? []));

  // Spec 25: a caixa de envio. A chave é renovada a cada edição do texto e reaproveitada ao tentar de novo.
  /** O backend conta code points; String.length conta UTF-16 e travaria emojis antes do limite. */
  protected tamanhoTexto(t: string): number {
    return caracteres(apararComoServidor(t));
  }

  protected readonly limiteMensagem = LIMITE_MENSAGEM_PAINEL;
  protected readonly texto = signal('');
  protected readonly enviando = signal(false);
  protected readonly feedback = signal<FeedbackEnvio | null>(null);
  protected readonly textoValido = computed(() => {
    const tamanho = this.tamanhoTexto(this.texto());
    return tamanho > 0 && tamanho <= LIMITE_MENSAGEM_PAINEL;
  });
  private chave = crypto.randomUUID();

  // Spec 25: as imagens abertas, por id da mensagem (a ordem de inserção é a do mais antigo ao mais novo).
  private readonly imagens = signal<Map<number, ImagemAberta>>(new Map());
  protected readonly imagensDaBolha = computed(() => {
    const abertas = this.imagens();
    const mapa = new Map<number, ImagemDaBolha>();
    for (const m of this.mensagens()) {
      if (m.tipo !== 'imagem') continue;
      const aberta = abertas.get(m.id);
      mapa.set(m.id, { disponivel: !!m.imagem, estado: aberta?.estado ?? 'nenhuma', url: aberta?.url ?? null });
    }
    return mapa;
  });
  protected readonly pelosPainel = computed(
    () => new Set(this.mensagens().filter((m) => m.origem_envio === 'painel').map((m) => m.id)),
  );

  private busca?: Subscription;
  // Cada troca de conversa (e a destruição) abre uma nova visita: a ação em voo da anterior não
  // destrava nem recarrega a tela nova, e o aviso dela diz de qual conversa era.
  private visita = 0;
  private destruido = false;

  constructor() {
    effect(() => {
      this.id();
      untracked(() => {
        this.visita++;
        this.ocupado.set(false);
        this.detalhe.set(null);
        this.anteriores.set([]);
        this.inicioAlcancado.set(false);
        this.carregandoAnteriores.set(false);
        this.erroAnteriores.set(null);
        this.forcarFim = false;
        this.enviando.set(false);
        this.texto.set('');
        this.feedback.set(null);
        this.atualizadoEm.set(null);
        this.falhaDesde.set(null);
        this.aba.set('situacao');
        this.detalhesAbertos.set(false);
        this.destacado.set(null);
        this.chave = crypto.randomUUID();
        this.revogarImagens();
        this.carregar();
      });
    });
    interval(INTERVALO_ATENDIMENTO_MS)
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.carregar(true));
    this.destroyRef.onDestroy(() => {
      this.visita++;
      this.destruido = true;
      this.busca?.unsubscribe();
      this.revogarImagens();
    });
  }

  protected carregar(silencioso = false): void {
    const id = this.id();
    if (!Number.isSafeInteger(id)) {
      this.busca?.unsubscribe();
      this.carregando.set(false);
      this.erro.set('Conversa inválida: abra pela lista do atendimento.');
      return;
    }
    this.busca?.unsubscribe();
    if (!silencioso) {
      this.carregando.set(true);
      this.erro.set(null);
    }
    this.busca = this.servico.detalhe(id).subscribe({
      next: (d) => {
        if (!Object.is(id, this.id())) return;
        // Rola ao fim na primeira carga, depois de enviar, ou se o histórico já estava no fim
        const el = this.historico()?.nativeElement;
        const noFim = !el || el.scrollHeight - el.scrollTop - el.clientHeight <= FOLGA_FIM_PX;
        const rolar = noFim || this.forcarFim;
        this.forcarFim = false;
        this.guardarQueSaiuDaJanela(d);
        this.detalhe.set(d);
        if (rolar) this.rolarParaOFim();
        if (this.focarEnvio) {
          this.focarEnvio = false;
          afterNextRender(() => document.getElementById('atendimento-envio-texto')?.focus(), { injector: this.injector });
        }
        this.carregando.set(false);
        this.erro.set(null);
        this.atualizadoEm.set(new Date());
        this.falhaDesde.set(null);
      },
      error: (e: unknown) => {
        if (!Object.is(id, this.id())) return;
        this.carregando.set(false);
        if (!silencioso || !this.detalhe()) {
          this.erro.set(mensagemErro(e, 'Não foi possível carregar a conversa.'));
        } else if (!this.falhaDesde()) {
          this.falhaDesde.set(new Date());
        }
      },
    });
  }

  // A janela das últimas mensagens do detalhe anda com o polling: o que saiu dela por cima passa para as
  // anteriores, para não abrir buraco entre as páginas carregadas e o detalhe.
  private guardarQueSaiuDaJanela(novo: DetalheAtendimento): void {
    const antigas = this.detalhe()?.mensagens ?? [];
    if (!this.anteriores().length || !antigas.length || !novo.mensagens.length) return;
    const menor = Math.min(...novo.mensagens.map((m) => m.id));
    const saiu = antigas.filter((m) => m.id < menor);
    if (!saiu.length) return;
    this.anteriores.update((a) => {
      const ids = new Set(a.map((m) => m.id));
      return [...a, ...saiu.filter((m) => !ids.has(m.id))].sort((x, y) => x.id - y.id);
    });
  }

  private rolarParaOFim(): void {
    afterNextRender(
      {
        write: () => {
          const e = this.historico()?.nativeElement;
          if (e) e.scrollTop = e.scrollHeight;
        },
      },
      { injector: this.injector },
    );
  }

  protected carregarAnteriores(d: DetalheAtendimento): void {
    const mais = this.mensagens();
    if (this.carregandoAnteriores() || !mais.length) return;
    const id = d.conversa_id;
    const visita = this.visita;
    this.carregandoAnteriores.set(true);
    this.erroAnteriores.set(null);
    this.servico
      .mensagensAnteriores(id, mais[0].id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (pagina) => {
          if (visita !== this.visita) return;
          // Entram em cima: guarda a distância até o fim para a posição de leitura não pular
          const el = this.historico()?.nativeElement;
          const ateOFim = el ? el.scrollHeight - el.scrollTop : 0;
          this.anteriores.update((a) => [...pagina.mensagens, ...a]);
          if (pagina.proximo === null) this.inicioAlcancado.set(true);
          this.carregandoAnteriores.set(false);
          afterNextRender(
            {
              write: () => {
                const e = this.historico()?.nativeElement;
                if (e) e.scrollTop = e.scrollHeight - ateOFim;
                // O botão sumiu (acabaram as anteriores) ou continua: o foco não fica no body
                if (document.activeElement === document.body) {
                  const alvo = e?.querySelector<HTMLElement>('#atendimento-carregar-anteriores, #atendimento-inicio');
                  (alvo ?? e)?.focus();
                }
              },
            },
            { injector: this.injector },
          );
        },
        error: (e: unknown) => {
          if (visita !== this.visita) return;
          this.carregandoAnteriores.set(false);
          this.erroAnteriores.set(mensagemErro(e, 'Não foi possível carregar as mensagens anteriores.'));
        },
      });
  }

  protected verResposta(pedidoId: number): void {
    this.aba.set('ia');
    this.detalhesAbertos.set(true);
    this.destacado.set(pedidoId);
    afterNextRender(
      () => document.querySelector<HTMLElement>(`[data-pedido="${pedidoId}"]`)?.scrollIntoView?.({ block: 'center' }),
      { injector: this.injector },
    );
  }

  protected teclaNasAbas(e: KeyboardEvent): void {
    const passo = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
    if (!passo) return;
    const i = this.abas.findIndex((a) => a.id === this.aba());
    const proxima = this.abas[(i + passo + this.abas.length) % this.abas.length];
    this.aba.set(proxima.id);
    e.preventDefault();
    document.getElementById('atendimento-aba-' + proxima.id)?.focus();
  }

  protected situacao(p: PedidoReal): SituacaoPedido {
    if (p.erro) return { rotulo: 'Falhou', classe: 'otz-tag--erro', icone: 'pi-times-circle' };
    if (p.descartada_motivo === 'enviando') {
      return { rotulo: 'Enviando ao cliente', classe: 'otz-tag--neutra', icone: 'pi-spinner' };
    }
    if (p.descartada_motivo) {
      return { rotulo: `Descartada: ${this.rotuloDescarte(p.descartada_motivo)}`, classe: '', icone: 'pi-circle' };
    }
    if (!p.acao) return { rotulo: this.aguardandoResposta(p), classe: 'otz-tag--neutra', icone: 'pi-clock' };
    if (p.acao === 'responder' && p.enviadas > 0) {
      return { rotulo: 'Enviada', classe: 'otz-tag--concluido', icone: 'pi-check-circle' };
    }
    return { rotulo: 'Concluída', classe: 'otz-tag--neutra', icone: 'pi-check' };
  }

  protected descreverEvento(ev: EventoAtendimento): string {
    const daAgenda = descricaoDoEventoDaAgenda(ev);
    if (daAgenda) return daAgenda;
    const tipo = TIPOS_DE_EVENTO[ev.tipo] ?? ev.tipo;
    const rotulo = (e: string | null) => (e ? (ROTULO_ESTADO[e as EstadoAtendimento] ?? e) : '?');
    const mudanca = ev.de || ev.para ? `: ${rotulo(ev.de)} → ${rotulo(ev.para)}` : '';
    const origem = ORIGENS[ev.origem] ?? ev.origem;
    const motivo = typeof ev.dados?.['motivo'] === 'string' ? ev.dados['motivo'] : '';
    const sufixo = motivo ? ` · ${motivoLegivel(motivo, ev.origem)}` : '';
    return `${tipo}${mudanca} (${origem})${sufixo}`;
  }

  protected resumoPedido(p: PedidoReal): string {
    if (p.erro) return `Falhou: ${p.erro}`;
    if (!p.acao) return this.aguardandoResposta(p);
    if (p.acao === 'responder') {
      return `${ROTULO_ACAO.responder}: ${p.enviadas} de ${p.mensagens.length} mensagem(ns) enviada(s)`;
    }
    if (p.acao === 'transferir') {
      return `${ROTULO_ACAO.transferir}: ${p.enviadas ? 'mensagem enviada ao cliente' : 'nada enviado'}`;
    }
    return ROTULO_ACAO.nao_responder;
  }

  // Spec 31: sem ação ainda, quem deve responder depende do provedor (ausente = empresa)
  private aguardandoResposta(p: PedidoReal): string {
    return p.provedor === 'nuvem' ? 'Aguardando a IA' : 'Aguardando a empresa';
  }

  protected rotuloDescarte(motivo: string): string {
    return rotuloDoCodigo(ROTULO_DESCARTE_RESPOSTA, motivo);
  }

  protected digitar(valor: string): void {
    this.texto.set(valor);
    this.chave = crypto.randomUUID();
    this.feedback.set(null);
  }

  protected enviar(d: DetalheAtendimento): void {
    const texto = apararComoServidor(this.texto());
    if (!this.podeEnviar() || this.enviando() || !this.textoValido()) return;
    const visita = this.visita;
    this.enviando.set(true);
    this.feedback.set(null);
    this.servico.enviarMensagem(d.conversa_id, this.chave, texto).subscribe({
      next: (r) => {
        if (visita !== this.visita) {
          const resultado = r.status === 202 ? 'envio sem confirmação, confira no celular.' : 'mensagem enviada.';
          this.avisos.sucesso(`${d.nome || contatoLegivel(d.jid)}: ${resultado}`);
          return;
        }
        this.enviando.set(false);
        this.texto.set('');
        this.chave = crypto.randomUUID();
        if (r.status === 202) {
          this.feedback.set({
            tom: 'alerta',
            texto: 'Não foi possível confirmar o envio. Confira no celular antes de mandar de novo.',
          });
        } else {
          this.avisos.sucesso(
            d.estado === 'ia' ? 'Mensagem enviada. A conversa passou para você' : 'Mensagem enviada.',
          );
        }
        this.forcarFim = true;
        this.carregar(true);
        this.servico.carregar(true);
      },
      error: (e: unknown) => {
        if (visita !== this.visita) {
          this.avisos.erro(e, 'Não foi possível enviar a mensagem.', d.nome || contatoLegivel(d.jid));
          return;
        }
        this.enviando.set(false);
        this.feedback.set({ tom: 'erro', texto: this.erroDoEnvio(e) });
      },
    });
  }

  private erroDoEnvio(e: unknown): string {
    if (!(e instanceof HttpErrorResponse)) return mensagemErro(e, 'Não foi possível enviar a mensagem.');
    const detalhe = (e.error as { detail?: unknown } | null)?.detail;
    if (e.status === 502) return 'A mensagem não foi enviada. Tente de novo.';
    if (e.status === 429) return 'Muitas mensagens seguidas. Espere um minuto.';
    if (e.status === 409) {
      switch (detalhe) {
        case 'conversa_ocupada':
          return 'A conversa está ocupada. Tente de novo em alguns segundos.';
        case 'numero_indisponivel':
          return 'O número desta conversa está desconectado.';
        case 'conversa_nao_autorizada':
          return 'Esta conversa não aceita mensagens pelo painel.';
        case 'em_andamento':
          return 'O envio anterior ainda está em andamento. Espere um momento e confira no celular.';
        case 'chave_reutilizada':
          // Uma chave nova libera o próximo envio do mesmo texto
          this.chave = crypto.randomUUID();
          return 'Não foi possível enviar esta mensagem. Tente de novo.';
      }
    }
    return mensagemErro(e, 'Não foi possível enviar a mensagem.');
  }

  protected verImagem(d: DetalheAtendimento, mensagemId: number): void {
    if (this.imagens().get(mensagemId)?.estado === 'carregando') return;
    const visita = this.visita;
    this.guardarImagem(mensagemId, { estado: 'carregando', url: null });
    this.servico.imagem(d.conversa_id, mensagemId).subscribe({
      next: (blob) => {
        if (visita !== this.visita) return;
        this.guardarImagem(mensagemId, { estado: 'pronta', url: URL.createObjectURL(blob) });
        this.limitarImagens();
      },
      error: () => {
        if (visita !== this.visita) return;
        this.guardarImagem(mensagemId, { estado: 'erro', url: null });
      },
    });
  }

  private guardarImagem(id: number, imagem: ImagemAberta): void {
    this.imagens.update((atual) => {
      const novo = new Map(atual);
      novo.delete(id);
      novo.set(id, imagem);
      return novo;
    });
  }

  // O objectURL mais antigo é revogado quando passa do máximo: a bolha volta a mostrar "Ver imagem".
  private limitarImagens(): void {
    const novo = new Map(this.imagens());
    for (const [id, imagem] of novo) {
      if ([...novo.values()].filter((i) => i.url).length <= MAXIMO_IMAGENS_ABERTAS) break;
      if (imagem.url) {
        URL.revokeObjectURL(imagem.url);
        novo.delete(id);
      }
    }
    this.imagens.set(novo);
  }

  private revogarImagens(): void {
    for (const imagem of this.imagens().values()) {
      if (imagem.url) URL.revokeObjectURL(imagem.url);
    }
    this.imagens.set(new Map());
  }

  protected mudarEstado(d: DetalheAtendimento, estado: EstadoAtendimento): void {
    if (this.ocupado()) return;
    const visita = this.visita;
    this.ocupado.set(true);
    this.servico.mudarEstado(d.conversa_id, estado).subscribe({
      next: () => this.depoisDaAcao(d, visita, `Estado: ${ROTULO_ESTADO[estado]}.`),
      error: (e: unknown) => this.falhaDaAcao(d, visita, e, 'Não foi possível mudar o estado.'),
    });
  }

  // Spec 37, D4: silenciar uma conversa que espera um colaborador corta a resposta a quem aguarda.
  protected silenciar(d: DetalheAtendimento): void {
    if (this.ocupado()) return;
    if (!(d.estado === 'humano' && d.aguardando_humano_desde)) {
      this.mudarEstado(d, 'silenciada');
      return;
    }
    const visita = this.visita;
    this.confirmacao
      .perguntar({
        titulo: 'Silenciar conversa',
        mensagem:
          `${d.nome || contatoLegivel(d.jid)} está aguardando um colaborador. Silenciada, a conversa sai da fila ` +
          'e ninguém responde ao cliente até alguém assumir ou devolver à IA.',
        confirmar: 'Silenciar',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (sim && visita === this.visita) this.mudarEstado(d, 'silenciada');
      });
  }

  protected bloquear(d: DetalheAtendimento): void {
    if (this.ocupado()) return;
    const visita = this.visita;
    this.confirmacao
      .perguntar({
        titulo: 'Bloquear contato',
        mensagem:
          `${d.nome || contatoLegivel(d.jid)} fica silenciado em ${d.numero_apelido}: a IA nunca vai atender este contato ` +
          'neste número. As mensagens continuam registradas.',
        confirmar: 'Bloquear',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.bloquear(d.numero_id, d.jid, null).subscribe({
          next: () => this.depoisDaAcao(d, visita, 'Contato bloqueado.'),
          error: (e: unknown) => this.falhaDaAcao(d, visita, e, 'Não foi possível bloquear o contato.'),
        });
      });
  }

  protected desbloquear(d: DetalheAtendimento): void {
    if (this.ocupado()) return;
    const visita = this.visita;
    this.confirmacao
      .perguntar({
        titulo: 'Desbloquear contato',
        mensagem:
          `${d.nome || contatoLegivel(d.jid)} volta a ser atendido em ${d.numero_apelido}. ` +
          'A conversa fica com o colaborador até alguém passar para a IA.',
        confirmar: 'Desbloquear',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.desbloquear(d.numero_id, d.jid).subscribe({
          next: () => this.depoisDaAcao(d, visita, 'Contato desbloqueado: a conversa fica com o colaborador.'),
          error: (e: unknown) => this.falhaDaAcao(d, visita, e, 'Não foi possível desbloquear o contato.'),
        });
      });
  }

  protected apagarDados(d: DetalheAtendimento): void {
    if (this.ocupado()) return;
    const visita = this.visita;
    this.confirmacao
      .perguntar({
        titulo: 'Apagar dados do cliente',
        mensagem:
          `Apaga de vez as mensagens, as respostas da IA, o estado e os eventos de ${d.nome || contatoLegivel(d.jid)} ` +
          `em ${d.numero_apelido}. Em outros números o cliente continua como está` +
          (d.bloqueado ? ', e o bloqueio deste número é mantido.' : '.') +
          '\nNão apaga o que o WhatsApp guarda fora do bot nem os avisos já enviados ao grupo interno.',
        confirmar: 'Apagar dados',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.apagarContato(d.numero_id, d.jid).subscribe({
          next: (r) => {
            const outra = this.outraConversa(d);
            const mensagem = `Dados do cliente apagados: ${r.mensagens} mensagem(ns), ${r.pedidos} resposta(s) da IA.`;
            this.avisos.sucesso(outra ? `${outra}: ${mensagem}` : mensagem);
            if (visita === this.visita) this.ocupado.set(false);
            this.servico.carregar(true);
            // A conversa não existe mais: volta para a lista
            if (this.mostrando(d.conversa_id)) void this.router.navigate(this.baseDaLista());
          },
          error: (e: unknown) => this.falhaDaAcao(d, visita, e, 'Não foi possível apagar os dados do cliente.'),
        });
      });
  }

  private depoisDaAcao(d: DetalheAtendimento, visita: number, mensagem: string): void {
    const outra = this.outraConversa(d);
    this.avisos.sucesso(outra ? `${outra}: ${mensagem}` : mensagem);
    if (visita === this.visita) this.ocupado.set(false);
    if (this.mostrando(d.conversa_id)) this.carregar(true);
    this.servico.carregar(true);
  }

  private falhaDaAcao(d: DetalheAtendimento, visita: number, e: unknown, padrao: string): void {
    this.avisos.erro(e, padrao, this.outraConversa(d));
    if (visita === this.visita) this.ocupado.set(false);
  }

  // O prefixo segue a conversa na tela (por id), não a visita: voltar para a mesma conversa
  // antes da resposta é estar lendo ela.
  private mostrando(conversaId: number): boolean {
    return !this.destruido && Object.is(conversaId, this.id());
  }

  private outraConversa(d: DetalheAtendimento): string | undefined {
    return this.mostrando(d.conversa_id) ? undefined : d.nome || contatoLegivel(d.jid);
  }
}
