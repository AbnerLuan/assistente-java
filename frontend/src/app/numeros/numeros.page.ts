import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnInit,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { interval } from 'rxjs';
import { Numero, ResumoDoNumero } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService, perfilDoStatus } from '../core/status.service';
import { AtendimentoService } from '../atendimento/atendimento.service';
import { AjudaImports } from '../shared/ajuda';
import { AtualizacaoComponent } from '../shared/atualizacao';
import { AcoesNumero, motivoSemExclusao } from './acoes-numero';
import { NumerosService, conexaoDoNumero, dicaDoMotivo, rotuloDaConexao } from './numeros.service';
import { whatsappLegivel } from '../shared/formatos-da-equipe';
import { ROTULO_HORARIO, textoDoMotivo } from './numero/motivo-ia';

export { motivoSemExclusao };

export const INTERVALO_LISTA_MS = 15_000;

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Variante e ícone do otz-tag por status: o texto ao lado diz o status (nunca só a cor). Valor fora
// do contrato fica com a tag padrão e o texto cru.
const TAG_STATUS: Record<string, { classe: string; icone: string }> = {
  conectado: { classe: 'otz-tag--concluido', icone: 'pi-check-circle' },
  conectando: { classe: 'otz-tag--andamento', icone: 'pi-spinner' },
  desconectado: { classe: 'otz-tag--erro', icone: 'pi-times-circle' },
};
const TAG_PADRAO = { classe: '', icone: 'pi-circle' };

@Component({
  selector: 'app-numeros-page',
  imports: [DatePipe, RouterLink, AjudaImports, AtualizacaoComponent],
  providers: [AcoesNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './numeros.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Números</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          @if (noAtendimento()) {
            Cada número e se a IA está respondendo nele agora. A conexão se atualiza sozinha a cada 15 segundos.
          } @else {
            Os números conectados a esta instalação. A conexão se atualiza sozinha a cada 15 segundos.
          }
        </p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        @if (podeEditar()) {
          <button class="otz-botao" type="button" (click)="acoes.conectarNovo()">
            <i class="pi pi-plus" aria-hidden="true"></i>Conectar novo
          </button>
          <app-ajuda chave="numeros.conectarNovo" />
        } @else {
          <!-- Spec 13: só ver, sem conectar nem as ações da linha -->
          <app-ajuda chave="acesso.soLeitura" [comRotulo]="true" />
        }
      </div>
    </header>

    <section class="otz-card">
      <app-como-funciona chave="numeros.pareamento" />
    </section>

    @if (servico.lista().length) {
      <app-atualizacao [atualizadoEm]="servico.atualizadoEm()" [falhaDesde]="servico.falhaDesde()" />
    }

    @if (servico.carregando() && !servico.lista().length) {
      <section class="otz-card" aria-label="Números">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando os números</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (servico.erro(); as mensagem) {
      <section class="otz-card" aria-label="Números">
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar os números</p>
          <p class="otz-estado__texto">{{ mensagem }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="servico.carregar()">
            Tentar de novo
          </button>
        </div>
      </section>
    } @else if (!servico.lista().length) {
      <section class="otz-card" aria-label="Números">
        <div class="otz-estado">
          <i class="pi pi-whatsapp otz-estado__icone" aria-hidden="true"></i>
          <p class="otz-estado__titulo">Nenhum número cadastrado</p>
          <p class="otz-estado__texto">Conecte o primeiro número para começar a receber as mensagens dele aqui.</p>
          @if (podeEditar()) {
            <button class="otz-botao" type="button" (click)="acoes.conectarNovo()">
              <i class="pi pi-plus" aria-hidden="true"></i>Conectar novo
            </button>
          }
        </div>
      </section>
    } @else {
      <section class="otz-card" aria-labelledby="numeros-titulo-lista">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="numeros-titulo-lista">Números</h2>
          <!-- Fora dos cabeçalhos da tabela, para o ícone não entrar no nome das colunas. -->
          <div class="otz-secao__acoes">
            <app-ajuda chave="numeros.status" [comRotulo]="true" />
            @if (podeEditar() && !noAtendimento()) {
              <app-ajuda chave="numeros.acoes" [comRotulo]="true" />
            }
          </div>
        </div>
        <div class="otz-tabela-rolagem">
          <table
            class="otz-tabela numeros__tabela"
            [class.numeros__tabela--cartoes]="noAtendimento()"
            aria-labelledby="numeros-titulo-lista"
          >
            <thead>
              <tr>
                <th scope="col">Número</th>
                @if (!noAtendimento()) {
                  <th scope="col">Telefone</th>
                }
                <th scope="col">Conexão</th>
                @if (noAtendimento()) {
                  <th scope="col">Recebendo mensagens</th>
                  <th scope="col">Quem responde agora</th>
                  <th scope="col">Horário agora</th>
                  <th scope="col">Grupo</th>
                  <th scope="col" class="otz-num">Aguardam</th>
                  <th scope="col" class="otz-num">Sugestões</th>
                } @else {
                  <th scope="col">Desde</th>
                  <th scope="col" class="otz-num">Conversas</th>
                }
                <th scope="col" class="numeros__coluna-acoes"><span class="otz-sr-only">Ações</span></th>
              </tr>
            </thead>
            <tbody>
              @for (n of servico.lista(); track n.id) {
                <tr [attr.data-numero]="n.id">
                  <td class="numeros__apelido" data-rotulo="Número">
                    <span class="numeros__linha">
                      @if (noAtendimento()) {
                        <a class="numeros__nome" [routerLink]="['/numeros', n.id]" data-abrir-apelido>{{ n.apelido }}</a>
                      } @else {
                        <strong>{{ n.apelido }}</strong>
                      }
                      @if (n.principal) {
                        <span class="otz-tag otz-tag--neutra otz-tag--pequena">Principal</span>
                        <app-ajuda chave="numeros.principal" />
                      }
                      @if (n.id === numeroDeComandos()) {
                        <!-- Spec 27: o número que recebe os pedidos de tarefa dos colaboradores -->
                        <span class="otz-tag otz-tag--neutra otz-tag--pequena" data-papel="comandos">Comandos</span>
                        <app-ajuda chave="numeros.comandos" />
                      }
                    </span>
                    <!-- Spec X, lote 4 (X15): no atendimento o nome da conexão (atend-…) fica só na aba Conexão do número -->
                    @if (!noAtendimento()) {
                      <code class="numeros__instancia">{{ n.instancia }}</code>
                    }
                    @if (noAtendimento() && n.telefone) {
                      <span class="numeros__instancia">{{ legivel(n.telefone) }}</span>
                    }
                  </td>
                  @if (!noAtendimento()) {
                    <td class="numeros__sem-quebra" data-rotulo="Telefone">
                      @if (n.telefone) {
                        {{ legivel(n.telefone) }}
                      } @else {
                        <em>Não pareado</em>
                      }
                    </td>
                  }
                  <td data-rotulo="Conexão">
                    <span class="numeros__status">
                      <span [attr.data-status]="n.status">
                        <span class="otz-tag" [class]="tagStatus(n).classe">
                          <i class="pi" [class]="tagStatus(n).icone" aria-hidden="true"></i>{{ rotuloDoStatus(n) }}
                        </span>
                      </span>
                      @if (dica(n); as d) {
                        <span class="numeros__dica" data-dica-motivo>{{ d }}</span>
                      }
                      @if (n.aviso; as aviso) {
                        <span class="otz-tag otz-tag--erro otz-tag--pequena" data-aviso-duplicado>
                          <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>{{ aviso }}
                        </span>
                      }
                      @if (!noAtendimento() && !n.ativo) {
                        <span class="numeros__linha">
                          <span class="otz-tag otz-tag--pequena">
                            <i class="pi pi-pause" aria-hidden="true"></i>Inativo
                          </span>
                          <app-ajuda chave="numeros.ativo" />
                        </span>
                      }
                    </span>
                  </td>
                  @if (noAtendimento()) {
                    <td data-rotulo="Recebendo mensagens">
                      <span class="numeros__linha">
                        @if (n.ativo) {
                          <span class="otz-tag otz-tag--concluido otz-tag--pequena" data-ativo>Sim</span>
                        } @else {
                          <span class="otz-tag otz-tag--pequena" data-inativo>
                            <i class="pi pi-pause" aria-hidden="true"></i>Não
                          </span>
                        }
                        <app-ajuda chave="numeros.ativo" />
                      </span>
                    </td>
                    <td class="numeros__resposta" data-rotulo="Quem responde agora" data-quem-responde>
                      {{ quemResponde(n) }}
                    </td>
                    <td data-rotulo="Horário agora" data-horario-agora>{{ horarioAgora(n.id) }}</td>
                    <td data-rotulo="Grupo" data-grupo>{{ grupo(n.id) }}</td>
                    <td class="otz-num" data-rotulo="Aguardam" data-aguardando>
                      @if (resumoDe(n.id); as r) {
                        @if (podeFila()) {
                          <a routerLink="/atendimento/aguardando" [queryParams]="{ numero: n.id }">{{ r.aguardando }}</a>
                        } @else {
                          {{ r.aguardando }}
                        }
                      } @else {
                        —
                      }
                    </td>
                    <td class="otz-num" data-rotulo="Sugestões" data-sugestoes>
                      @if (resumoDe(n.id); as r) {
                        @if (podeSombra()) {
                          <a routerLink="/atendimento/sombra" [queryParams]="{ numero: n.id }">{{
                            r.sugestoes_sem_avaliacao
                          }}</a>
                        } @else {
                          {{ r.sugestoes_sem_avaliacao }}
                        }
                      } @else {
                        —
                      }
                    </td>
                  } @else {
                    <td class="numeros__sem-quebra" data-rotulo="Desde">
                      @if (n.status_em) {
                        {{ n.status_em | date: 'dd/MM/yyyy HH:mm' }}
                      } @else {
                        <em>Sem registro</em>
                      }
                    </td>
                    <td class="otz-num" data-rotulo="Conversas">{{ milhar(n.conversas) }}</td>
                  }
                  <td class="numeros__acoes">
                    <div class="numeros__celula-acoes">
                      @if (noAtendimento()) {
                        <!-- Spec 38, D6: na linha só o Abrir; as ações da conexão ficam na página do número -->
                        <a
                          class="otz-botao otz-botao--secundario"
                          [routerLink]="['/numeros', n.id]"
                          data-acao="abrir"
                          [attr.aria-label]="'Abrir ' + n.apelido"
                        >
                          Abrir
                        </a>
                      } @else if (podeEditar()) {
                        @if (acoes.ocupado() === n.id) {
                          <button
                            class="otz-botao otz-botao--secundario"
                            type="button"
                            disabled
                            aria-busy="true"
                            title="Aguarde"
                            [attr.aria-label]="'Aguarde: ação em andamento em ' + n.apelido"
                          >
                            <i class="pi pi-spinner" aria-hidden="true"></i>Aguarde
                          </button>
                        } @else {
                          <span class="numeros__botoes">
                            @if (conexaoDe(n) !== 'conectado') {
                              <button
                                class="otz-botao otz-botao--secundario"
                                type="button"
                                [attr.aria-label]="'Reconectar ' + n.apelido"
                                data-acao="reconectar"
                                (click)="acoes.reconectar(n, false, botaoReconectar(n.id))"
                              >
                                <i class="pi pi-refresh" aria-hidden="true"></i>Reconectar
                              </button>
                            }
                            @if (conexaoDe(n) === 'conectado' || conexaoDe(n) === 'conectando') {
                              <button
                                class="otz-botao otz-botao--secundario"
                                type="button"
                                [attr.aria-label]="'Desconectar ' + n.apelido"
                                data-acao="desconectar"
                                (click)="acoes.desconectar(n)"
                              >
                                <i class="pi pi-sign-out" aria-hidden="true"></i>Desconectar
                              </button>
                            }
                            <button
                              class="otz-botao otz-botao--secundario"
                              type="button"
                              [attr.aria-label]="(n.ativo ? 'Desativar ' : 'Ativar ') + n.apelido"
                              data-acao="ativo"
                              (click)="acoes.alternarAtivo(n)"
                            >
                              <i class="pi" [class]="n.ativo ? 'pi-pause' : 'pi-play'" aria-hidden="true"></i>
                              {{ n.ativo ? 'Desativar' : 'Ativar' }}
                            </button>
                            @if (motivo(n); as m) {
                              <button
                                class="otz-botao otz-botao--secundario"
                                type="button"
                                disabled
                                [attr.aria-label]="'Excluir ' + n.apelido + ': ' + minuscula(m)"
                                [title]="m"
                              >
                                <i class="pi pi-trash" aria-hidden="true"></i>Excluir
                              </button>
                            } @else {
                              <button
                                class="otz-botao otz-botao--secundario"
                                type="button"
                                [attr.aria-label]="'Excluir ' + n.apelido"
                                data-acao="excluir"
                                (click)="acoes.excluir(n)"
                              >
                                <i class="pi pi-trash" aria-hidden="true"></i>Excluir
                              </button>
                            }
                          </span>
                          @if (motivo(n); as m) {
                            <span class="numeros__motivo" data-motivo>{{ m }}</span>
                          }
                        }
                      }
                    </div>
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      </section>
    }
  `,
})
export class NumerosPage implements OnInit {
  protected readonly servico = inject(NumerosService);
  protected readonly acoes = inject(AcoesNumero);
  private readonly status = inject(StatusService);
  private readonly euService = inject(EuService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly podeEditar = computed(() => this.euService.podeEditar('numeros'));
  protected readonly podeFila = computed(() => this.euService.pode('atendimento_fila'));
  protected readonly podeSombra = computed(() => this.euService.pode('atendimento_sombra'));
  private readonly atendimento = inject(AtendimentoService);
  protected readonly noAtendimento = computed(() => perfilDoStatus(this.status.status()) === 'ATENDIMENTO');
  // Spec 27, só no ATENDIMENTO e com a função de ver a configuração do número: qual é o número de comandos.
  protected readonly numeroDeComandos = signal<number | null>(null);
  private readonly buscaConfig = computed(() => this.noAtendimento() && this.euService.pode('atendimento_config'));

  // Spec 38: o resumo de cada número (só ATENDIMENTO); sem ele as colunas ficam com "—".
  private readonly resumos = signal<Map<number, ResumoDoNumero> | null>(null);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly motivo = motivoSemExclusao;

  constructor() {
    effect(() => {
      if (this.buscaConfig()) {
        untracked(() => {
          this.carregarComandos();
          this.carregarResumos();
        });
      } else {
        untracked(() => {
          this.resumos.set(null);
        });
      }
    });
    // Só enquanto a tela está aberta: o takeUntilDestroyed para o polling ao sair dela.
    interval(INTERVALO_LISTA_MS)
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        this.servico.carregar(true);
        if (this.buscaConfig()) this.carregarResumos();
      });
  }

  ngOnInit(): void {
    this.servico.carregar();
  }

  // Sem a marca se falhar: a tela de Números não depende do módulo de atendimento.
  private carregarComandos(): void {
    this.atendimento
      .numeroDeComandos()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (r) => this.numeroDeComandos.set(typeof r?.numero_id === 'number' ? r.numero_id : null),
        error: () => this.numeroDeComandos.set(null),
      });
  }

  private carregarResumos(): void {
    this.atendimento
      .resumoDosNumeros()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (lista) =>
          this.resumos.set(Array.isArray(lista) ? new Map(lista.map((r) => [r.numero_id, r])) : null),
        error: () => this.resumos.set(null),
      });
  }

  protected resumoDe(id: number): ResumoDoNumero | null {
    return this.resumos()?.get(id) ?? null;
  }

  protected quemResponde(n: Numero): string {
    const r = this.resumoDe(n.id);
    return r ? textoDoMotivo(r.motivo, null, r.frase) : '—';
  }

  protected horarioAgora(id: number): string {
    const r = this.resumoDe(id);
    return r ? ROTULO_HORARIO[r.horario] : '—';
  }

  protected grupo(id: number): string {
    const r = this.resumoDe(id);
    return r ? (r.grupo_configurado ? 'Configurado' : 'Sem grupo') : '—';
  }

  protected tagStatus(n: Numero): { classe: string; icone: string } {
    // hasOwn: o status vem do servidor e não pode casar com constructor, toString etc. do protótipo.
    const c = n.conexao ?? n.status;
    return Object.hasOwn(TAG_STATUS, c) ? TAG_STATUS[c] : TAG_PADRAO;
  }

  // Um formatador só para o número (U5 lote 2): "(85) 98466-2609"
  protected readonly legivel = whatsappLegivel;

  protected conexaoDe(n: Numero) {
    return conexaoDoNumero(n);
  }

  protected rotuloDoStatus(n: Numero): string {
    return rotuloDaConexao(n);
  }

  protected dica(n: Numero): string | null {
    return dicaDoMotivo(n);
  }

  protected milhar(valor: number): string {
    return valor.toLocaleString('pt-BR');
  }

  protected minuscula(texto: string): string {
    return texto.charAt(0).toLowerCase() + texto.slice(1);
  }

  // O Reconectar clicado virou spinner antes de a janela abrir: o foco volta ao da linha.
  protected botaoReconectar(id: number): () => HTMLElement | null {
    return () => this.host.nativeElement.querySelector<HTMLElement>(`tr[data-numero="${id}"] [data-acao="reconectar"]`);
  }
}
