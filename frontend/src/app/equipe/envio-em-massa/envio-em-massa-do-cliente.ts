import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, Injectable, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink, RouterOutlet } from '@angular/router';
import { CONTEXTO_DOS_ENVIOS, ContextoDosEnvios } from '../../atendimento/envios/contexto-dos-envios';
import { EnviosService } from '../../atendimento/envios/envios.service';
import { Numero } from '../../core/api';
import { nomeDoCliente } from '../../core/nome-do-cliente';
import { mensagemErro } from '../../shared/erro';
import { AbasDaFicha } from '../abas-da-ficha';
import { AcessosDoClienteService } from '../acessos-do-cliente/acessos-do-cliente.service';
import { EquipeService } from '../equipe.service';
import { FaixaDoAcessoDaFicha } from '../faixa-do-acesso-da-ficha';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';

// Os números do cliente da ficha, lidos pelo acesso da equipe (o serviço de números do painel lê os da própria instalação)
@Injectable()
export class NumerosDoClienteDaFicha {
  private readonly http = inject(HttpClient);
  private readonly acesso = inject(AcessoNaFicha);
  private readonly destruida = inject(DestroyRef);

  readonly lista = signal<Numero[]>([]);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);

  carregar(): void {
    this.carregando.set(true);
    this.http.get<Numero[]>('/api/numeros', { context: this.acesso.httpContext() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (lista) => {
        this.lista.set(lista);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.carregando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível carregar os números do cliente.'));
      },
    });
  }
}

// Spec O, O5 (D7): a aba Envio em massa da ficha de UM cliente. A equipe opera o envio em massa pelo acesso da F4 (auditado; `ver` ao entrar, "Passar a editar" para criar, pausar ou cancelar),
// mesmo com a função desligada para o cliente. São as telas de sempre (lista, novo e detalhe), compostas com um contexto: a base das rotas é a da ficha, os pedidos levam o token do acesso e os
// números são os do cliente. O servidor segue com as mesmas travas (intervalo aleatório, janela, aviso de bloqueio, aceite e limite diário por número) e o limite do cliente.
@Component({
  selector: 'app-envio-em-massa-do-cliente',
  imports: [RouterLink, RouterOutlet, AbasDaFicha, FaixaDoAcessoDaFicha],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // O AcessoNaFicha vem do pai da ficha (FichaDoClienteRaiz): um acesso por visita, não por aba (spec U5 lote 3, U7)
  providers: [
    NumerosDoClienteDaFicha,
    EnviosService,
    {
      provide: CONTEXTO_DOS_ENVIOS,
      useFactory: (): ContextoDosEnvios => {
        const acesso = inject(AcessoNaFicha);
        const numeros = inject(NumerosDoClienteDaFicha);
        return {
          get base(): string {
            return `/equipe/clientes/${acesso.clienteId()}/envio-em-massa`;
          },
          conversas: null,
          semTituloNaLista: true,
          httpContext: () => acesso.httpContext(),
          podeEditar: computed(() => acesso.modo() === 'editar'),
          numeros: numeros.lista,
          carregandoNumeros: numeros.carregando,
          carregarNumeros: () => numeros.carregar(),
        };
      },
    },
  ],
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Envio em massa</h1>
        <p class="otz-cabecalho-pagina__subtitulo" data-cliente>{{ nomeDoCliente(cliente()) }}</p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/acessos', clienteId()]" data-acessos>Acessos do cliente</a>
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', clienteId()]">Voltar à ficha</a>
      </div>
    </header>

    <app-abas-da-ficha [clienteId]="clienteId()" />

    <app-faixa-do-acesso-da-ficha [acesso]="acesso"
      textoVer="Você está vendo os envios deste cliente só para leitura. A abertura fica registrada na auditoria dele. Para criar, pausar, retomar ou cancelar um envio, passe a editar." />

    @if (acesso.modo() !== null) {
      @if (ligada() === false) {
        <p class="otz-campo__ajuda" role="status" data-funcao-desligada>
          A função Envio em massa está desligada para este cliente: ele não vê o item no painel. A equipe opera aqui mesmo assim.
        </p>
      }
      <router-outlet />
    }
  `,
})
export class EnvioEmMassaDoCliente implements OnInit {
  protected readonly acesso = inject(AcessoNaFicha);
  private readonly equipe = inject(EquipeService);
  private readonly acessos = inject(AcessosDoClienteService);
  readonly clienteId = input.required<number>();

  protected readonly nomeDoCliente = nomeDoCliente;
  protected readonly cliente = signal<{ id: number; nome: string } | null>(null);
  // Se a equipe liberou a função para o cliente (só para avisar; o acesso da equipe não depende disso). Nulo até a resposta.
  protected readonly ligada = signal<boolean | null>(null);

  ngOnInit(): void {
    this.equipe.ficha(this.clienteId()).subscribe({ next: (f) => this.cliente.set(f.cliente), error: () => undefined });
    this.acessos.acessos(this.clienteId()).subscribe({
      next: (d) => this.ligada.set(d.funcoes.find((f) => f.funcao === 'envio_em_massa')?.ligada ?? false),
      error: () => undefined,
    });
    this.acesso.abrir(this.clienteId());
  }
}
