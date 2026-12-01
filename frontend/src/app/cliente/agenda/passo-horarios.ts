import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { mensagemErro } from '../../shared/erro';
import { FUSOS_DO_BRASIL, HorarioDoCliente } from '../configurar.service';
import { DiaEditavel, EditorDeHorario, diasDoHorario, horarioDosDias } from '../editor-de-horario';
import { AgendaConfigService } from './agenda-config.service';
import { ConfiguracaoDaAgendaOut } from './agenda.tipos';
import { AcoesDoPasso, PassoDaAgenda } from './passo-base';
import { ErrosDeCampo, errosDoServidor, validarDias } from './validacoes-da-agenda';

const FUSO_PADRAO = 'America/Sao_Paulo';

interface HorarioDeQuemAtende {
  id: number;
  nome: string;
  proprio: boolean;
  dias: DiaEditavel[];
  erros: ErrosDeCampo;
}

// Passo 3 (spec AG2, DAG2.14 e DAG2.16): o horário da agenda e, com mais de um profissional, o de cada um ("Mesmo horário da agenda" ou "Horário próprio").
@Component({
  selector: 'app-passo-horarios',
  imports: [AcoesDoPasso, EditorDeHorario],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    <form class="otz-grade" novalidate (submit)="$event.preventDefault(); enviar()" data-form data-passo="horarios">
      <section class="otz-card" aria-labelledby="ag-horarios">
        <h2 class="otz-secao__titulo" id="ag-horarios">Horários</h2>
        <p class="otz-kpi__referencia">Os horários em que a agenda aceita marcação. A IA continua respondendo fora deles.</p>
        <fieldset class="agenda-campos" [disabled]="!editavel()">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="ag-fuso">Fuso horário</label>
            <select class="otz-campo__controle" id="ag-fuso" (change)="fuso.set(valorDe($event))">
              @for (f of fusos(); track f.valor) {
                <option [value]="f.valor" [selected]="fuso() === f.valor">{{ f.rotulo }}</option>
              }
            </select>
          </div>
          <app-editor-de-horario [dias]="dias()" (diasMudaram)="mudarDias($event)" />
          @for (e of errosDaAgenda(); track e) {
            <p class="otz-campo__erro" role="alert" data-erro-campo data-erro-dia>{{ e }}</p>
          }

          @for (p of profissionais(); track p.id) {
            <div class="agenda-item" data-profissional>
              <h3 class="otz-secao__titulo">{{ p.nome }}</h3>
              <div class="agenda-opcoes" role="radiogroup" [attr.aria-label]="'Horário de ' + p.nome">
                <label class="agenda-opcao">
                  <input type="radio" [name]="'ag-prof-' + p.id" data-horario="agenda" [checked]="!p.proprio" (change)="escolherHorario(p.id, false)" />
                  <span>Mesmo horário da agenda</span>
                </label>
                <label class="agenda-opcao">
                  <input type="radio" [name]="'ag-prof-' + p.id" data-horario="proprio" [checked]="p.proprio" (change)="escolherHorario(p.id, true)" />
                  <span>Horário próprio</span>
                </label>
              </div>
              @if (p.proprio) {
                <app-editor-de-horario [dias]="p.dias" (diasMudaram)="mudarDiasDe(p.id, $event)" />
                @for (e of listar(p.erros); track e) {
                  <p class="otz-campo__erro" role="alert" data-erro-campo data-erro-dia>{{ e }}</p>
                }
              }
            </div>
          }
        </fieldset>
      </section>

      @if (erroGeral(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="gravar">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
        </div>
      }
      @if (avisoDeSalvo()) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>Salvo.</span>
        </div>
      }
      <app-acoes-do-passo
        [guiado]="guiado()"
        [primeiro]="primeiro()"
        [editavel]="editavel()"
        [salvando]="salvando()"
        [sujo]="sujoAgora()"
        (voltar)="voltou.emit()"
        (descartar)="descartar()"
      />
    </form>
  `,
})
export class PassoHorarios extends PassoDaAgenda {
  private readonly servico = inject(AgendaConfigService);

  protected readonly fuso = signal(FUSO_PADRAO);
  protected readonly dias = signal<DiaEditavel[]>([]);
  protected readonly profissionais = signal<HorarioDeQuemAtende[]>([]);
  protected readonly errosDaAgenda = signal<string[]>([]);
  private feriados: string[] | undefined;

  // O fuso gravado entra na lista mesmo fora dela: a tela não troca o que está gravado sem a pessoa pedir
  protected readonly fusos = computed(() =>
    FUSOS_DO_BRASIL.some((f) => f.valor === this.fuso()) ? FUSOS_DO_BRASIL : [{ valor: this.fuso(), rotulo: this.fuso() }, ...FUSOS_DO_BRASIL],
  );

  protected carregar(config: ConfiguracaoDaAgendaOut): void {
    this.fuso.set(config.agenda.fuso || FUSO_PADRAO);
    this.dias.set(diasDoHorario(config.agenda.expediente));
    this.feriados = config.agenda.expediente?.feriados;
    const ativos = config.recursos.filter((r) => r.tipo === 'profissional' && r.ativo).sort((a, b) => a.ordem - b.ordem || a.id - b.id);
    this.profissionais.set(
      ativos.length > 1
        ? ativos.map((r) => ({ id: r.id, nome: r.nome, proprio: r.expediente !== null, dias: diasDoHorario(r.expediente), erros: {} }))
        : [],
    );
    this.errosDaAgenda.set([]);
  }

  protected fotografiaAtual(): string {
    return JSON.stringify([
      this.fuso(),
      horarioDosDias(this.dias(), this.feriados),
      this.profissionais().map((p) => [p.id, p.proprio ? horarioDosDias(p.dias) : null]),
    ]);
  }

  descartar(): void {
    this.carregar(this.config());
    this.fixarGravado();
    this.erroGeral.set(null);
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLSelectElement).value;
  }

  protected listar(erros: ErrosDeCampo): string[] {
    return Object.values(erros);
  }

  protected mudarDias(dias: DiaEditavel[]): void {
    this.dias.set(dias);
    this.errosDaAgenda.set([]);
  }

  protected mudarDiasDe(id: number, dias: DiaEditavel[]): void {
    this.profissionais.update((l) => l.map((p) => (p.id === id ? { ...p, dias, erros: {} } : p)));
  }

  protected escolherHorario(id: number, proprio: boolean): void {
    this.profissionais.update((l) =>
      l.map((p) => {
        if (p.id !== id) return p;
        // Ao abrir "Horário próprio" pela primeira vez, parte do horário da agenda
        const dias = proprio && !p.proprio && !p.dias.some((d) => d.aberto) ? this.dias().map((d) => ({ ...d, faixas: d.faixas.map((f) => [...f] as [string, string]) })) : p.dias;
        return { ...p, proprio, dias };
      }),
    );
  }

  protected async gravar(): Promise<boolean> {
    const errosDaAgenda = Object.values(validarDias(this.dias()));
    this.errosDaAgenda.set(errosDaAgenda);
    let ok = errosDaAgenda.length === 0;
    this.profissionais.update((l) =>
      l.map((p) => {
        const erros = p.proprio ? validarDias(p.dias) : {};
        if (Object.keys(erros).length) ok = false;
        return { ...p, erros };
      }),
    );
    if (!ok) return false;

    const config = this.config();
    const expediente = horarioDosDias(this.dias(), this.feriados);
    const antes = JSON.stringify([config.agenda.fuso || FUSO_PADRAO, horarioDosDias(diasDoHorario(config.agenda.expediente), this.feriados)]);
    if (antes !== JSON.stringify([this.fuso(), expediente])) {
      try {
        await firstValueFrom(this.servico.gravar({ expediente, fuso: this.fuso() }));
      } catch (e) {
        const erros = errosDoServidor(e, mensagemErro(e, 'Não foi possível salvar. Tente de novo.'));
        if (erros['expediente'] || erros['fuso']) this.errosDaAgenda.set([erros['expediente'] ?? erros['fuso']]);
        else this.erroGeral.set(Object.values(erros).join(' '));
        return false;
      }
    }

    let falhou = false;
    for (const p of this.profissionais()) {
      const original = config.recursos.find((r) => r.id === p.id)?.expediente ?? null;
      const novo: HorarioDoCliente | null = p.proprio ? horarioDosDias(p.dias, original?.feriados) : null;
      if (JSON.stringify(original && horarioDosDias(diasDoHorario(original), original.feriados)) === JSON.stringify(novo)) continue;
      try {
        await firstValueFrom(this.servico.gravarRecurso(p.id, { expediente: novo }));
      } catch (e) {
        falhou = true;
        const erros = errosDoServidor(e, mensagemErro(e, 'Não foi possível salvar. Tente de novo.'));
        this.profissionais.update((l) => l.map((x) => (x.id === p.id ? { ...x, erros } : x)));
      }
    }
    return !falhou;
  }
}
