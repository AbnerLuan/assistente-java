import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { EuService } from '../../core/eu.service';
import { NaoEncontradaPage } from '../../layout/nao-encontrada.page';
import { Confirmacao } from '../../shared/confirmacao';
import { mensagemErro } from '../../shared/erro';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { AgendaService } from './agenda.service';
import {
  CalendarioDaAgenda,
  DIAS_DA_SEMANA,
  EntradaDaEspera,
  EntradaIn,
  ListaDeEsperaOut,
  PERIODOS_DO_DIA,
  horaDaOferta,
} from './agenda.tipos';
import { textoDoErro } from './erros-do-calendario';

// Agenda › Lista de espera (spec AG6, DG6.8): quem espera um horário, por serviço, com o que pediu e, se já recebeu a oferta, "ofertado ... vale até ...". A equipe inclui
// (nome e telefone: acha ou abre a conversa) e tira da lista. O número no topo são os horários que a lista de espera recuperou nos últimos 30 dias.
@Component({
  selector: 'app-espera-da-agenda',
  imports: [RouterLink, NaoEncontradaPage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    @if (naoEncontrada()) {
      <app-nao-encontrada-page />
    } @else {
      <div class="agenda-topo">
        <h1 class="otz-cabecalho-pagina__titulo">Lista de espera</h1>
        <div class="cliente-acoes">
          <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda" data-voltar>Voltar à agenda</a>
        </div>
      </div>

      @if (erro(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="espera">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
        </div>
      }
      @if (aviso(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-aviso="espera">
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
        </div>
      }

      @if (lista(); as l) {
        @if (!l.ligada) {
          <p class="otz-kpi__referencia" data-desligada>A lista de espera não está ligada nesta agenda. Ligue em Configurar › IA e avisos.</p>
        }
        <section class="otz-card" aria-labelledby="esp-indicador">
          <h2 class="otz-secao__titulo" id="esp-indicador">Horários recuperados</h2>
          <p data-recuperados>{{ l.recuperados }}</p>
          <p class="otz-kpi__referencia">Horários que abriram e a lista de espera reocupou nos últimos {{ l.dias_do_indicador }} dias.</p>
        </section>

        @if (podeEditar() && l.ligada) {
          <section class="otz-card" aria-labelledby="esp-incluir">
            <h2 class="otz-secao__titulo" id="esp-incluir">Incluir na lista</h2>
            <form class="agenda-linha" novalidate (submit)="$event.preventDefault(); incluir()" data-incluir>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="esp-servico">Serviço</label>
                <select class="otz-campo__controle" id="esp-servico" [value]="servicoId()" (change)="servicoId.set(numero($event))">
                  <option value="0">Escolha…</option>
                  @for (s of servicos(); track s.id) {
                    <option [value]="s.id">{{ s.nome }}</option>
                  }
                </select>
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="esp-nome">Nome</label>
                <input class="otz-campo__controle" id="esp-nome" maxlength="120" [value]="nome()" (input)="nome.set(texto($event))" />
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="esp-telefone">Telefone</label>
                <input class="otz-campo__controle" id="esp-telefone" inputmode="tel" [value]="telefone()" (input)="telefone.set(texto($event))" />
              </div>
              <fieldset class="otz-campo" data-dias>
                <legend class="otz-campo__rotulo">Dias (vazio: qualquer)</legend>
                @for (d of dias; track d.valor) {
                  <label><input type="checkbox" [attr.data-dia]="d.valor" [checked]="diasEscolhidos().includes(d.valor)" (change)="alternar(diasEscolhidos, d.valor)" /> {{ d.rotulo }}</label>
                }
              </fieldset>
              <fieldset class="otz-campo" data-periodos>
                <legend class="otz-campo__rotulo">Períodos (vazio: qualquer)</legend>
                @for (p of periodos; track p.valor) {
                  <label><input type="checkbox" [attr.data-periodo]="p.valor" [checked]="periodosEscolhidos().includes(p.valor)" (change)="alternar(periodosEscolhidos, p.valor)" /> {{ p.rotulo }}</label>
                }
              </fieldset>
              <button type="submit" class="otz-botao cliente-alvo" data-incluir-enviar [disabled]="ocupado()">Incluir</button>
            </form>
          </section>
        }

        @for (grupo of porServico(); track grupo.servico) {
          <section class="otz-card" [attr.data-servico]="grupo.servico" aria-label="Lista de espera de {{ grupo.servico }}">
            <h2 class="otz-secao__titulo">{{ grupo.servico }}</h2>
            <table class="otz-tabela">
              <thead>
                <tr>
                  <th scope="col">Contato</th>
                  <th scope="col">Quer</th>
                  <th scope="col">Desde</th>
                  <th scope="col">Situação</th>
                  <th scope="col"><span class="otz-sr-only">Ações</span></th>
                </tr>
              </thead>
              <tbody>
                @for (e of grupo.entradas; track e.id) {
                  <tr data-entrada [attr.data-situacao]="e.situacao">
                    <th scope="row">{{ e.contato }}</th>
                    <td>{{ e.preferencia || 'qualquer horário' }}</td>
                    <td>{{ desde(e) }}</td>
                    <td data-situacao-texto>
                      @if (e.situacao === 'ofertada') {
                        Ofertado {{ hora(e.ofertado_inicio) }}, vale até {{ horaDe(e.ofertado_ate) }}
                      } @else {
                        Esperando
                      }
                    </td>
                    <td>
                      @if (podeEditar()) {
                        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-tirar (click)="tirar(e)">Tirar da lista</button>
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </section>
        } @empty {
          <p class="otz-kpi__referencia" data-vazio>Ninguém na lista de espera.</p>
        }
      } @else if (!erro()) {
        <p class="otz-kpi__referencia" role="status">Carregando…</p>
      }
    }
  `,
})
export class EsperaDaAgendaPage implements OnInit {
  private readonly servico = inject(AgendaService);
  private readonly confirmacao = inject(Confirmacao);
  private readonly eu = inject(EuService);
  private readonly painel = inject(PainelDoClienteService);

  protected readonly dias = DIAS_DA_SEMANA;
  protected readonly periodos = PERIODOS_DO_DIA;
  protected readonly hora = horaDaOferta;
  protected readonly lista = signal<ListaDeEsperaOut | null>(null);
  protected readonly calendario = signal<CalendarioDaAgenda | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly naoEncontrada = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly servicoId = signal(0);
  protected readonly nome = signal('');
  protected readonly telefone = signal('');
  protected readonly diasEscolhidos = signal<string[]>([]);
  protected readonly periodosEscolhidos = signal<string[]>([]);

  protected readonly podeEditar = computed(() => this.eu.podeEditar('agenda') && this.painel.painel()?.ver_como?.modo !== 'ver');
  protected readonly servicos = computed(() => this.calendario()?.servicos ?? []);
  protected readonly porServico = computed(() => {
    const grupos = new Map<string, EntradaDaEspera[]>();
    for (const e of this.lista()?.entradas ?? []) grupos.set(e.servico, [...(grupos.get(e.servico) ?? []), e]);
    return [...grupos].map(([servico, entradas]) => ({ servico, entradas }));
  });

  ngOnInit(): void {
    void this.carregar();
  }

  protected texto(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected numero(evento: Event): number {
    return Number((evento.target as HTMLSelectElement).value) || 0;
  }

  protected alternar(sinal: { update: (f: (v: string[]) => string[]) => void }, valor: string): void {
    sinal.update((atual) => (atual.includes(valor) ? atual.filter((x) => x !== valor) : [...atual, valor]));
  }

  protected desde(e: EntradaDaEspera): string {
    const m = e.criado_em.match(/^(\d{4})-(\d{2})-(\d{2})/);
    return m ? `${m[3]}/${m[2]}` : '';
  }

  protected horaDe(iso: string | null): string {
    const m = iso?.match(/T(\d{2}:\d{2})/);
    return m ? m[1] : '';
  }

  protected async carregar(): Promise<void> {
    this.erro.set(null);
    try {
      const [lista, calendario] = await Promise.all([firstValueFrom(this.servico.espera()), firstValueFrom(this.servico.calendario())]);
      this.lista.set(lista);
      this.calendario.set(calendario);
    } catch (e) {
      if ((e as { status?: number })?.status === 404) this.naoEncontrada.set(true);
      else this.erro.set(mensagemErro(e, 'Não foi possível ler a lista de espera. Tente de novo.'));
    }
  }

  protected async incluir(): Promise<void> {
    this.erro.set(null);
    this.aviso.set(null);
    if (!this.servicoId() || !this.nome().trim() || !this.telefone().trim()) {
      this.erro.set('Escolha o serviço e informe o nome e o telefone.');
      return;
    }
    const corpo: EntradaIn = {
      servico_id: this.servicoId(),
      nome: this.nome().trim(),
      telefone: this.telefone().trim(),
      dias: this.diasEscolhidos(),
      periodos: this.periodosEscolhidos(),
    };
    this.ocupado.set(true);
    try {
      await firstValueFrom(this.servico.incluirNaEspera(corpo));
      this.aviso.set('Pessoa incluída na lista de espera.');
      this.nome.set('');
      this.telefone.set('');
      this.diasEscolhidos.set([]);
      this.periodosEscolhidos.set([]);
      await this.carregar();
    } catch (e) {
      this.erro.set(textoDoErro(e, 'Não foi possível incluir na lista. Tente de novo.'));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async tirar(e: EntradaDaEspera): Promise<void> {
    this.erro.set(null);
    this.aviso.set(null);
    const ok = await firstValueFrom(
      this.confirmacao.perguntar({
        titulo: 'Tirar da lista de espera?',
        mensagem: e.situacao === 'ofertada' ? `${e.contato} já recebeu a oferta de um horário: ele volta a ficar livre.` : `${e.contato} deixa de ser avisada se um horário abrir.`,
        confirmar: 'Tirar da lista',
        cancelar: 'Voltar',
      }),
    );
    if (!ok) return;
    try {
      await firstValueFrom(this.servico.tirarDaEspera(e.id));
      this.aviso.set('Pessoa tirada da lista de espera.');
      await this.carregar();
    } catch (erro) {
      this.erro.set(textoDoErro(erro, 'Não foi possível tirar da lista. Tente de novo.'));
      await this.carregar();
    }
  }
}
