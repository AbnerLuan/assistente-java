import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { mensagemErro } from '../../shared/erro';
import { NumerosService } from '../../numeros/numeros.service';
import { SeletorDeNumero } from '../seletor-de-numero';

const BASE = '/api/cliente/agenda';

export interface AvisosDaAgendaOut {
  avisos: Record<string, boolean>;
  resumo_hora: string;
  telefones: { id: number; telefone: string }[];
}
export interface GrupoDoNumero {
  jid: string;
  nome?: string;
}

// Spec AG7 (DG7.8 a DG7.11): os avisos ligados e a hora do resumo, os telefones do dono e o grupo da equipe de cada número.
export const AVISOS: { chave: string; rotulo: string }[] = [
  { chave: 'marcado_ia', rotulo: 'A IA marcou um horário' },
  { chave: 'remarcado_ia', rotulo: 'A IA remarcou' },
  { chave: 'cancelado_ia', rotulo: 'A IA cancelou' },
  { chave: 'pendente', rotulo: 'Há um horário esperando aprovação' },
  { chave: 'espera', rotulo: 'Vagou um horário para a lista de espera' },
  { chave: 'resumo', rotulo: 'Resumo da manhã' },
  { chave: 'sem_confirmacao', rotulo: 'Quem ainda não confirmou' },
];
export const HORA_VALIDA = /^([01]\d|2[0-3]):[0-5]\d$/;

@Component({
  selector: 'app-equipe-no-whatsapp',
  imports: [SeletorDeNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    <section class="otz-card" aria-labelledby="ag-equipe" data-equipe-whatsapp>
      <h2 class="otz-secao__titulo" id="ag-equipe">A equipe pelo WhatsApp</h2>
      <p class="otz-kpi__referencia">
        No grupo da equipe, escreva "agenda" no começo da mensagem para consultar e alterar a agenda. Os avisos de transferência também vão para esse grupo.
      </p>
      <fieldset class="agenda-campos" [disabled]="!editavel()">
        <app-seletor-de-numero [numeros]="numeros.lista()" [valor]="numeroId()" idDoCampo="ag-equipe-numero" (escolher)="escolher($event)" />
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="ag-equipe-grupo">Grupo da equipe</label>
          <select class="otz-campo__controle" id="ag-equipe-grupo" data-grupo (change)="gravarGrupo(valorDe($event))">
            <option value="" [selected]="!grupo()">Nenhum</option>
            @for (g of grupos(); track g.jid) {
              <option [value]="g.jid" [selected]="grupo() === g.jid">{{ g.nome || g.jid }}</option>
            }
          </select>
        </div>
      </fieldset>

      <h3 class="otz-secao__titulo">Avisos</h3>
      <fieldset class="agenda-campos" [disabled]="!editavel()">
        <div class="agenda-opcoes">
          @for (a of avisosDisponiveis; track a.chave) {
            <label class="agenda-opcao">
              <input type="checkbox" [attr.data-aviso]="a.chave" [checked]="ligado(a.chave)" (change)="alternar(a.chave, $any($event.target).checked)" />
              <span>{{ a.rotulo }}</span>
            </label>
          }
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="ag-resumo-hora">Hora do resumo da manhã</label>
          <input class="otz-campo__controle" type="time" id="ag-resumo-hora" data-resumo-hora [value]="resumoHora()" (input)="resumoHora.set(valorDe($event))" />
        </div>
        <button type="button" class="otz-botao cliente-alvo" data-salvar-avisos [disabled]="salvando()" (click)="salvarAvisos()">Salvar avisos</button>
      </fieldset>

      <h3 class="otz-secao__titulo">Telefones do dono</h3>
      <p class="otz-kpi__referencia">Recebem o resumo e os avisos no WhatsApp, das 08:00 às 20:00. Estes números não recebem respostas da IA.</p>
      <ul class="agenda-lista" data-telefones>
        @for (t of telefones(); track t.id) {
          <li>
            <span>{{ t.telefone }}</span>
            <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" [attr.data-remover]="t.id" [disabled]="!editavel()" (click)="remover(t.id)">Remover</button>
          </li>
        }
      </ul>
      @if (telefones().length < 3) {
        <fieldset class="agenda-campos" [disabled]="!editavel()">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="ag-telefone">Novo telefone (com DDD)</label>
            <input class="otz-campo__controle" id="ag-telefone" data-telefone inputmode="tel" [value]="novoTelefone()" (input)="novoTelefone.set(valorDe($event))" />
          </div>
          <button type="button" class="otz-botao cliente-alvo" data-adicionar [disabled]="salvando() || !novoTelefone().trim()" (click)="adicionar()">Adicionar</button>
        </fieldset>
      }

      @if (erro(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="equipe"><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span></div>
      }
      @if (salvo()) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo><i class="pi pi-check-circle" aria-hidden="true"></i><span>Salvo.</span></div>
      }
    </section>
  `,
})
export class EquipeNoWhatsapp implements OnInit {
  private readonly http = inject(HttpClient);
  protected readonly numeros = inject(NumerosService);
  readonly editavel = input(true);

  protected readonly avisosDisponiveis = AVISOS;
  protected readonly escolhido = signal<number | null>(null);
  protected readonly numeroId = computed(() => {
    const lista = this.numeros.lista();
    const id = this.escolhido();
    return id !== null && lista.some((n) => n.id === id) ? id : (lista[0]?.id ?? null);
  });
  protected readonly grupos = signal<GrupoDoNumero[]>([]);
  protected readonly grupo = signal<string | null>(null);
  protected readonly avisos = signal<Record<string, boolean>>({});
  protected readonly resumoHora = signal('07:30');
  protected readonly telefones = signal<{ id: number; telefone: string }[]>([]);
  protected readonly novoTelefone = signal('');
  protected readonly salvando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly salvo = signal(false);

  ngOnInit(): void {
    if (!this.numeros.lista().length) this.numeros.carregar();
    void this.carregarAvisos();
    void this.carregarGrupos();
  }

  protected ligado(chave: string): boolean {
    return this.avisos()[chave] !== false;
  }

  protected alternar(chave: string, ligado: boolean): void {
    this.avisos.update((a) => ({ ...a, [chave]: ligado }));
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected escolher(id: number | null): void {
    this.escolhido.set(id);
    void this.carregarGrupos();
  }

  private async carregarAvisos(): Promise<void> {
    try {
      this.aplicar(await firstValueFrom(this.http.get<AvisosDaAgendaOut>(`${BASE}/avisos`)));
    } catch (e) {
      this.erro.set(mensagemErro(e, 'Não foi possível carregar os avisos.'));
    }
  }

  private aplicar(v: AvisosDaAgendaOut): void {
    this.avisos.set(v.avisos);
    this.resumoHora.set(v.resumo_hora);
    this.telefones.set(v.telefones);
  }

  private async carregarGrupos(): Promise<void> {
    const id = this.numeroId();
    if (id === null) return;
    try {
      this.grupos.set(await firstValueFrom(this.http.get<GrupoDoNumero[]>(`${BASE}/numeros/${id}/grupos`)));
      this.grupo.set((await firstValueFrom(this.http.get<{ grupo_interno_jid: string | null }>(`/api/cliente/atendimento/${id}`))).grupo_interno_jid);
    } catch (e) {
      this.erro.set(mensagemErro(e, 'Não foi possível carregar os grupos.'));
    }
  }

  protected async gravarGrupo(jid: string): Promise<void> {
    const id = this.numeroId();
    if (id === null) return;
    await this.agir(async () => {
      await firstValueFrom(this.http.put(`${BASE}/numeros/${id}/grupo`, { grupo_jid: jid || null }));
      this.grupo.set(jid || null);
    });
  }

  protected async salvarAvisos(): Promise<void> {
    if (!HORA_VALIDA.test(this.resumoHora())) {
      this.erro.set('Informe a hora do resumo no formato 07:30.');
      return;
    }
    await this.agir(async () => {
      this.aplicar(await firstValueFrom(this.http.put<AvisosDaAgendaOut>(`${BASE}/avisos`, { avisos: this.avisos(), resumo_hora: this.resumoHora() })));
    });
  }

  protected async adicionar(): Promise<void> {
    await this.agir(async () => {
      await firstValueFrom(this.http.post(`${BASE}/avisos/telefones`, { telefone: this.novoTelefone().trim() }));
      this.novoTelefone.set('');
      await this.carregarAvisos();
    });
  }

  protected async remover(id: number): Promise<void> {
    await this.agir(async () => {
      await firstValueFrom(this.http.delete(`${BASE}/avisos/telefones/${id}`));
      await this.carregarAvisos();
    });
  }

  private async agir(acao: () => Promise<void>): Promise<void> {
    this.erro.set(null);
    this.salvo.set(false);
    this.salvando.set(true);
    try {
      await acao();
      this.salvo.set(true);
    } catch (e) {
      this.erro.set(mensagemErro(e, 'Não foi possível salvar. Tente de novo.'));
    } finally {
      this.salvando.set(false);
    }
  }
}
