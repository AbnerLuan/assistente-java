import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Bloqueio, ConversaAtendimento } from '../../core/api';
import { AtendimentoService } from '../../atendimento/atendimento.service';
import { Confirmacao } from '../../shared/confirmacao';
import { Avisos } from '../../shared/avisos';
import { mensagemErro } from '../../shared/erro';
import { contatoLegivel, telefoneLegivel } from '../../shared/telefone';
import { AjudaImports } from '../../shared/ajuda';
import { NumeroContexto } from './numero-contexto';

const ILUSTRACOES = 'otz/ilustracoes';
const JID_CONTATO = /^\d{8,20}(@s\.whatsapp\.net)?$/;

// Spec 38, D8: os contatos bloqueados (sempre) e as conversas silenciadas (uma conversa) deste número.
@Component({
  selector: 'app-aba-contatos',
  imports: [DatePipe, AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aba.css',
  template: `
    @if (ctx.podeVerBloqueios()) {
      <section class="otz-card" aria-labelledby="titulo-bloqueios">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="titulo-bloqueios">Contatos bloqueados</h3>
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra" data-contagem>
              {{ bloqueios().length === 1 ? '1 contato' : bloqueios().length + ' contatos' }}
            </span>
          </div>
        </div>
        <div class="aba__secao">
          <p class="aba__nota">
            Bloquear vale para um contato, sempre: colegas, fornecedores e quem a IA nunca deve atender neste número.
            A conversa fica silenciada.
          </p>
          @if (erroBloqueios(); as e) {
            <p class="otz-campo__erro" role="alert">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ e }}
            </p>
            <div>
              <button class="otz-botao otz-botao--secundario" type="button" data-tentar-bloqueios (click)="tentarBloqueios()">
                Tentar de novo
              </button>
            </div>
          }
          @if (ctx.podeBloquear()) {
            <form class="otz-filtros" aria-label="Bloquear contato" (submit)="bloquear($event)">
              <div class="otz-campo" [class.otz-campo--invalido]="jidInvalido()">
                <label class="otz-campo__rotulo" for="bloqueio-jid">Número do contato</label>
                <input
                  class="otz-campo__controle"
                  id="bloqueio-jid"
                  data-fora-do-salvar
                  placeholder="5542999990000"
                  [value]="novoJid()"
                  (input)="novoJid.set($any($event.target).value)"
                  [attr.aria-invalid]="jidInvalido() ? 'true' : null"
                  [attr.aria-describedby]="jidInvalido() ? 'bloqueio-jid-erro' : null"
                />
                @if (jidInvalido()) {
                  <p id="bloqueio-jid-erro" class="otz-campo__erro">
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Use só os dígitos com DDI e DDD
                    (5542999990000) ou o jid terminado em &#64;s.whatsapp.net.
                  </p>
                }
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="bloqueio-motivo">Motivo (opcional)</label>
                <input
                  class="otz-campo__controle"
                  id="bloqueio-motivo"
                  maxlength="200"
                  [value]="novoMotivo()"
                  (input)="novoMotivo.set($any($event.target).value)"
                />
              </div>
              <div class="otz-campo aba__enviar">
                <button class="otz-botao" type="submit" [disabled]="ocupado() || !novoJid().trim() || jidInvalido()">
                  <i class="pi pi-ban" aria-hidden="true"></i>Bloquear
                </button>
              </div>
            </form>
          }
          @if (!bloqueios().length) {
            <div class="otz-estado">
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
              <p class="otz-estado__titulo">Nenhum contato bloqueado</p>
              <p class="otz-estado__texto">
                Bloqueie colegas e fornecedores para a IA nunca atender esses contatos neste número.
              </p>
            </div>
          } @else {
            <div class="otz-tabela-rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-labelledby="titulo-bloqueios">
                <thead>
                  <tr>
                    <th scope="col">Contato</th>
                    <th scope="col">Motivo</th>
                    <th scope="col" class="otz-num">Desde</th>
                    <th scope="col"><span class="otz-sr-only">Ações</span></th>
                  </tr>
                </thead>
                <tbody>
                  @for (b of bloqueios(); track b.jid) {
                    <tr>
                      <td class="aba__jid"><span [title]="b.jid">{{ contato(b.jid) }}</span></td>
                      <td class="aba__motivo">
                        @if (b.motivo) {
                          {{ b.motivo }}
                        } @else {
                          <em>Sem motivo</em>
                        }
                      </td>
                      <td class="otz-num aba__data">{{ b.criado_em | date: 'dd/MM/yyyy' }}</td>
                      <td class="aba__acoes">
                        @if (ctx.podeBloquear()) {
                          <button
                            class="otz-botao otz-botao--secundario"
                            type="button"
                            [attr.aria-label]="'Desbloquear ' + contato(b.jid)"
                            [disabled]="ocupado()"
                            (click)="desbloquear(b)"
                          >
                            <i class="pi pi-lock-open" aria-hidden="true"></i>Desbloquear
                          </button>
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </div>
      </section>
    }

    @if (ctx.podeVerConversas()) {
      <section class="otz-card" aria-labelledby="titulo-silenciadas">
        <div class="otz-secao__cabecalho">
          <h3 class="otz-secao__titulo" id="titulo-silenciadas">Conversas silenciadas</h3>
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra" data-contagem-silenciadas>
              {{ silenciadas().length === 1 ? '1 conversa' : silenciadas().length + ' conversas' }}
            </span>
          </div>
        </div>
        <div class="aba__secao">
          <p class="aba__nota">
            Silenciar vale para uma conversa: a IA não responde a ela até alguém tirar do silêncio.
          </p>
          @if (erroSilenciadas(); as e) {
            <p class="otz-campo__erro" role="alert">
              <i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ e }}
            </p>
            <div>
              <button class="otz-botao otz-botao--secundario" type="button" data-tentar-silenciadas (click)="tentarSilenciadas()">
                Tentar de novo
              </button>
            </div>
          }
          @if (!silenciadas().length) {
            <div class="otz-estado" data-sem-silenciadas>
              <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
              <p class="otz-estado__titulo">Nenhuma conversa silenciada</p>
            </div>
          } @else {
            <div class="otz-tabela-rolagem">
              <table class="otz-tabela otz-tabela--compacta" aria-labelledby="titulo-silenciadas">
                <thead>
                  <tr>
                    <th scope="col">Conversa</th>
                    <th scope="col"><span class="otz-sr-only">Ações</span></th>
                  </tr>
                </thead>
                <tbody>
                  @for (c of silenciadas(); track c.conversa_id) {
                    <tr [attr.data-conversa]="c.conversa_id">
                      <td class="aba__jid">
                        <strong>{{ nomeDaConversa(c) }}</strong>
                        @if (c.bloqueado) {
                          <span class="otz-tag otz-tag--pequena">Bloqueado</span>
                        }
                      </td>
                      <td class="aba__acoes">
                        @if (c.bloqueado) {
                          <span class="aba__nota">Desbloqueie o contato para tirar do silêncio</span>
                        } @else if (ctx.podeEditarConversas()) {
                          <button
                            class="otz-botao otz-botao--secundario"
                            type="button"
                            data-tirar-silencio="ia"
                            [attr.aria-label]="'Tirar do silêncio e passar para a IA: ' + nomeDaConversa(c)"
                            [disabled]="ocupado()"
                            (click)="tirarDoSilencio(c, 'ia')"
                          >
                            Passar para a IA
                          </button>
                          <button
                            class="otz-botao otz-botao--secundario"
                            type="button"
                            data-tirar-silencio="humano"
                            [attr.aria-label]="'Tirar do silêncio e passar para o colaborador: ' + nomeDaConversa(c)"
                            [disabled]="ocupado()"
                            (click)="tirarDoSilencio(c, 'humano')"
                          >
                            Passar para o colaborador
                          </button>
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </div>
      </section>
    }
  `,
})
export class AbaContatos {
  protected readonly ctx = inject(NumeroContexto);
  private readonly servico = inject(AtendimentoService);
  private readonly avisos = inject(Avisos);
  private readonly confirmacao = inject(Confirmacao);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly bloqueios = signal<Bloqueio[]>([]);
  protected readonly silenciadas = signal<ConversaAtendimento[]>([]);
  protected readonly erroBloqueios = signal<string | null>(null);
  protected readonly erroSilenciadas = signal<string | null>(null);
  protected readonly novoJid = signal('');
  protected readonly novoMotivo = signal('');
  protected readonly ocupado = signal(false);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly contato = contatoLegivel;
  protected readonly jidInvalido = computed(() => !!this.novoJid().trim() && !JID_CONTATO.test(this.novoJid().trim()));

  // Cada troca de número abre uma nova visita: a resposta de uma ação do número anterior não mexe na tela nova.
  private visita = 0;

  constructor() {
    effect(() => {
      const id = this.ctx.numeroId();
      // Bloqueios e conversas dependem das permissões; lidas aqui para a carga acompanhar o /api/eu
      this.ctx.podeVerBloqueios();
      this.ctx.podeVerConversas();
      untracked(() => {
        this.visita++;
        this.ocupado.set(false);
        this.novoJid.set('');
        this.novoMotivo.set('');
        this.bloqueios.set([]);
        this.silenciadas.set([]);
        if (Number.isSafeInteger(id)) {
          this.carregarBloqueios(id);
          this.carregarSilenciadas(id);
        }
      });
    });
  }

  protected nomeDaConversa(c: ConversaAtendimento): string {
    return c.nome?.trim() || telefoneLegivel(contatoLegivel(c.jid));
  }

  protected tentarBloqueios(): void {
    this.carregarBloqueios(this.ctx.numeroId());
  }

  protected tentarSilenciadas(): void {
    this.carregarSilenciadas(this.ctx.numeroId());
  }

  private carregarBloqueios(id: number): void {
    if (!this.ctx.podeVerBloqueios()) return;
    this.erroBloqueios.set(null);
    this.servico.bloqueios(id).subscribe({
      next: (lista) => {
        if (this.ctx.mostrando(id)) this.bloqueios.set(lista);
      },
      error: (e: unknown) => {
        if (this.ctx.mostrando(id)) {
          this.erroBloqueios.set(mensagemErro(e, 'Não foi possível carregar os contatos bloqueados.'));
        }
      },
    });
  }

  private carregarSilenciadas(id: number): void {
    if (!this.ctx.podeVerConversas()) return;
    this.erroSilenciadas.set(null);
    this.servico.silenciadas(id).subscribe({
      next: (lista) => {
        if (this.ctx.mostrando(id)) this.silenciadas.set(Array.isArray(lista) ? lista : []);
      },
      error: (e: unknown) => {
        if (this.ctx.mostrando(id)) {
          this.erroSilenciadas.set(mensagemErro(e, 'Não foi possível carregar as conversas silenciadas.'));
        }
      },
    });
  }

  protected bloquear(evento: Event): void {
    evento.preventDefault();
    const jid = this.novoJid().trim();
    if (this.ocupado() || !jid || this.jidInvalido() || !this.ctx.podeBloquear()) return;
    const id = this.ctx.numeroId();
    const visita = this.visita;
    const motivo = this.novoMotivo().trim() || null;
    // Spec 32: o mesmo diálogo do bloqueio pela conversa; "Cancelar" mantém o texto do campo.
    this.confirmacao
      .perguntar({
        titulo: 'Bloquear contato',
        mensagem:
          `${telefoneLegivel(contatoLegivel(jid))} fica silenciado em ${this.ctx.apelido()}: a IA nunca vai atender ` +
          'este contato neste número. As mensagens continuam registradas.',
        confirmar: 'Bloquear',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.bloquear(id, jid, motivo).subscribe({
          next: () => {
            this.avisos.sucesso(this.ctx.noNumero(id, 'Contato bloqueado.'));
            if (visita === this.visita) {
              this.ocupado.set(false);
              this.novoJid.set('');
              this.novoMotivo.set('');
            }
            if (this.ctx.mostrando(id)) {
              this.carregarBloqueios(id);
              this.carregarSilenciadas(id);
            }
          },
          error: (e: unknown) => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.erro(e, 'Não foi possível bloquear o contato.', this.ctx.outroNumero(id));
          },
        });
      });
  }

  protected desbloquear(b: Bloqueio): void {
    if (this.ocupado()) return;
    const id = b.numero_id;
    const visita = this.visita;
    this.confirmacao
      .perguntar({
        titulo: 'Desbloquear contato',
        mensagem:
          `${contatoLegivel(b.jid)} volta a ser atendido neste número. ` +
          'A conversa fica com o colaborador até alguém passar para a IA.',
        confirmar: 'Desbloquear',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.desbloquear(id, b.jid).subscribe({
          next: () => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.sucesso(this.ctx.noNumero(id, 'Contato desbloqueado: a conversa fica com o colaborador.'));
            if (this.ctx.mostrando(id)) {
              this.carregarBloqueios(id);
              this.carregarSilenciadas(id);
            }
          },
          error: (e: unknown) => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.erro(e, 'Não foi possível desbloquear o contato.', this.ctx.outroNumero(id));
          },
        });
      });
  }

  // CA38.10: a confirmação diz para onde a conversa vai; a mudança usa a rota de estado que já existe.
  protected tirarDoSilencio(c: ConversaAtendimento, destino: 'ia' | 'humano'): void {
    if (this.ocupado()) return;
    const id = this.ctx.numeroId();
    const visita = this.visita;
    const nome = this.nomeDaConversa(c);
    const para = destino === 'ia' ? 'a IA' : 'o colaborador';
    this.confirmacao
      .perguntar({
        titulo: 'Tirar do silêncio',
        mensagem:
          `A conversa com ${nome} sai do silêncio e passa para ${para}. ` +
          (destino === 'ia'
            ? 'A IA volta a responder, conforme o modo do número.'
            : 'A IA não responde: um colaborador cuida dela.'),
        confirmar: destino === 'ia' ? 'Passar para a IA' : 'Passar para o colaborador',
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (!sim || visita !== this.visita || this.ocupado()) return;
        this.ocupado.set(true);
        this.servico.mudarEstado(c.conversa_id, destino).subscribe({
          next: () => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.sucesso(this.ctx.noNumero(id, `${nome} saiu do silêncio e foi para ${para}.`));
            if (this.ctx.mostrando(id)) this.carregarSilenciadas(id);
          },
          error: (e: unknown) => {
            if (visita === this.visita) this.ocupado.set(false);
            this.avisos.erro(e, 'Não foi possível tirar a conversa do silêncio.', this.ctx.outroNumero(id));
          },
        });
      });
  }
}
