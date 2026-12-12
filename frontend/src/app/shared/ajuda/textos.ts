// Catálogo único dos textos de ajuda do painel (spec 11). Nenhum texto de ajuda fica solto nos
// templates: as telas usam só as chaves daqui. É o que se revisa e, um dia, se traduz.
//
// Os valores padrão citados vêm das mesmas constantes que as telas usam. Por isso esses textos são
// funções, lidas na hora de mostrar: trocar a constante muda o texto.
import { LIMITES_SENHA, PerfilInstalacao } from '../../core/api';
import { INTERVALO_STATUS_MS } from '../../core/status.service';
import {
  INTERVALO_ATENDIMENTO_MS,
  LIMITES_IA,
  PADROES_ATENDIMENTO,
  REGRAS_ATENDIMENTO,
  ROTULO_ESTADO,
} from '../../atendimento/atendimento.service';
import {
  INTERVALO_INDICADORES_MS,
  LIMITES_INDICADORES,
} from '../../atendimento/indicadores/indicadores.service';
import { JANELA_MEMORIA } from '../../conversas/conversas.service';
import { PRAZO_SERVICO } from '../../servicos/servicos.service';
import { PRAZO_TESTE_INTEGRACAO_S } from '../../docs/integracao.service';
import { LIMITES_ENVIO } from '../../atendimento/envios/envios.service';
import { INTERVALO_LOGS_MS } from '../../logs/logs.service';

// Spec 40, D8: cotação fixa (US$ 1 em reais) usada na estimativa dos Custos. Sem serviço externo: quem
// quiser outra informa no campo da tela de Custos.
export const COTACAO_USD_BRL_PADRAO = 5.5;

export type Texto = string | (() => string);

// Os três níveis do DESIGN.md (padrão "Ajuda") e os limites de cada um.
export const LIMITE_DICA = 160;
export const LIMITE_APOIO = 200;
export const LIMITE_FRASE = 200;
export const FRASES_COMO_FUNCIONA = { minimo: 2, maximo: 6 };

interface Comum {
  // Só aparece nesta instalação (spec 10: não se explica o que não existe no perfil). Sem perfil,
  // aparece nas duas.
  perfil?: PerfilInstalacao;
}

// Nível 1: ícone com tooltip. O rótulo dá o nome acessível ("Ajuda: <rótulo>").
export interface EntradaDica extends Comum {
  nivel: 'dica';
  rotulo: string;
  texto: Texto;
}

// Nível 2: linha fixa abaixo do campo, ligada a ele por aria-describedby.
export interface EntradaApoio extends Comum {
  nivel: 'apoio';
  texto: Texto;
}

// Nível 3: bloco recolhível "Como funciona", com frases curtas e/ou uma tabela pequena. `docs`
// é o título da seção do guia de cada perfil para o link "Ver na documentação".
export interface EntradaComoFunciona extends Comum {
  nivel: 'como-funciona';
  titulo: string;
  frases?: Texto[];
  tabela?: { colunas: [string, string]; linhas: [string, Texto][] };
  docs?: Partial<Record<PerfilInstalacao, string>>;
}

export type EntradaAjuda = EntradaDica | EntradaApoio | EntradaComoFunciona;

// "120 s" vira "2 min"; o que não fecha em minutos fica em segundos.
export function duracao(segundos: number): string {
  return segundos >= 60 && segundos % 60 === 0 ? `${segundos / 60} min` : `${segundos} s`;
}

const P = PADROES_ATENDIMENTO;
const R = REGRAS_ATENDIMENTO;
const L = LIMITES_INDICADORES;
const caracteresIa = (n: number) => `${n.toLocaleString('pt-BR')} caracteres`;

export const TEXTOS = {
  // --- Topo ---
  'topo.whatsapp': {
    nivel: 'dica',
    rotulo: 'Estado do WhatsApp',
    texto: () =>
      `Conexão do número principal com o WhatsApp, conferida a cada ${INTERVALO_STATUS_MS / 1000} segundos. ` +
      'Passe o mouse no estado para ver a hora da última mensagem.',
  },
  'topo.numeros': {
    nivel: 'dica',
    rotulo: 'Números conectados',
    texto:
      'Quantos dos números ativos estão conectados ao WhatsApp, pelo último estado conhecido de cada um. ' +
      'Os detalhes de cada número estão em Números.',
  },
  'topo.perfil': {
    nivel: 'dica',
    rotulo: 'Trocar de painel',
    texto:
      'Abre o painel da outra instalação nesta aba, já com a sessão aberta. Cada painel tem os próprios dados, e Sair ' +
      'encerra só o painel atual.',
  },

  // --- Agentes (só existe no PESSOAL) ---
  'agentes.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'Agentes e conversas',
    frases: [
      'Um agente é uma personalidade do assistente: as instruções, o modelo de IA e as ferramentas.',
      'Cada conversa é atendida por um agente só, escolhido no destino da conversa, em Conversas.',
      'Para ter vários agentes no mesmo número, crie no WhatsApp um grupo só com você e o assistente para cada agente.',
      'Em cada grupo, autorize a conversa, escolha o agente e ligue Responder sempre.',
      'Cada conversa tem a própria memória e o próprio gasto, mesmo quando duas usam o mesmo agente.',
    ],
    docs: { PESSOAL: 'Vários assistentes no mesmo número' },
  },
  'agentes.modelo': {
    nivel: 'dica',
    rotulo: 'Modelo',
    texto:
      'O modelo de IA que escreve as respostas deste agente. Os maiores respondem melhor e custam mais por mensagem.',
  },
  'agentes.systemPrompt': {
    nivel: 'apoio',
    texto:
      'Diga quem o assistente é, o tom e o que ele deve ou não fazer. Não ponha senhas, tokens nem dados de outras ' +
      'pessoas: o texto vai ao modelo em toda resposta.',
  },
  'agentes.ferramenta.lembretes': {
    nivel: 'dica',
    rotulo: 'Lembretes',
    texto: 'O assistente cria, lista e cancela lembretes desta conversa e manda a mensagem na hora marcada.',
  },
  'agentes.ferramenta.web_search': {
    nivel: 'dica',
    rotulo: 'Busca na web',
    texto:
      'O assistente pesquisa na internet quando a pergunta pede informação atual. Cada busca tem um custo, somado em ' +
      'Custos.',
  },
  'agentes.ferramenta.historico': {
    nivel: 'dica',
    rotulo: 'Busca no histórico antigo',
    texto:
      'O assistente procura nas mensagens antigas da mesma conversa o que ficou fora da memória recente. Nunca ' +
      'procura em outra conversa.',
  },
  'agentes.ferramenta.central': {
    nivel: 'dica',
    rotulo: 'Central (finanças e saúde)',
    texto:
      'O assistente lança e consulta finanças e saúde na Central. Só funciona na conversa individual do dono; nas ' +
      'outras, ele recusa.',
  },
  'agentes.duplicar': {
    nivel: 'dica',
    rotulo: 'Duplicar',
    texto:
      'Em Mais ações, Duplicar cria um agente novo com as mesmas instruções, modelo e ferramentas. Com alterações ' +
      'sem salvar, salve antes.',
  },
  'agentes.ativo': {
    nivel: 'dica',
    rotulo: 'Ativo',
    texto:
      'Agente inativo não pode ser escolhido como destino de conversa. Só dá para desativar quando nenhuma conversa ' +
      'usa este agente.',
  },

  // --- IA em camadas (spec I2/I3, CAI2.4) ---
  'ia.camada.regras': {
    nivel: 'dica',
    rotulo: 'Regras fixas',
    texto: 'Valem para todos os clientes, na hora em que são publicadas.',
  },
  'ia.camada.segmento.regras': {
    nivel: 'dica',
    rotulo: 'Regras do segmento',
    texto: 'Valem na hora para todos os números do segmento, se as regras do nicho estiverem ligadas. Usam a versão publicada.',
  },
  'ia.camada.segmento.textos': {
    nivel: 'dica',
    rotulo: 'Textos do modelo',
    texto:
      'Instruções, base, transferência e retomada são copiados quando o número nasce. Versão nova só chega ' +
      'pelo Aplicar na ficha, nos campos que o cliente não mudou.',
  },
  'ia.camada.ajustes': {
    nivel: 'dica',
    rotulo: 'Ajustes padrão',
    texto: 'Ainda não são aplicados aos números: hoje cada um usa o padrão de fábrica ou o ajuste próprio. A publicação fica registrada.',
  },
  'ia.camada.cliente': {
    nivel: 'dica',
    rotulo: 'O que é do cliente',
    texto: 'Instruções, o que a IA sabe, horário e mensagens deste número. Valem só para ele.',
  },

  // --- Conversas ---
  'conversas.apelido': {
    nivel: 'dica',
    rotulo: 'Apelido',
    texto:
      'Nome desta conversa no painel, também usado pelo bot para se referir à pessoa ou ao grupo. Nada muda no ' +
      'WhatsApp.',
  },
  'conversas.destino': {
    nivel: 'dica',
    rotulo: 'Destino',
    texto:
      'Quem responde a esta conversa. A troca vale a partir da próxima mensagem, e a memória da conversa continua.',
  },
  'conversas.autorizada': {
    nivel: 'dica',
    rotulo: 'Autorizada',
    texto:
      'Autorizada, o bot trata as mensagens desta conversa. Pendente, elas são ignoradas e não ficam guardadas até ' +
      'alguém autorizar.',
  },
  'conversas.responderSempre': {
    nivel: 'dica',
    rotulo: 'Responder sempre',
    texto:
      'Em grupo, o assistente responde a toda mensagem, sem precisar ser mencionado. Em conversa individual não muda ' +
      'nada.',
  },
  'conversas.limparApagar': {
    nivel: 'dica',
    rotulo: 'Recomeçar conversa e Apagar',
    texto:
      'Recomeçar apaga só o resumo; mensagens, fatos e dados da pessoa ficam. Apagar tira a conversa e o que é dela; ' +
      'o gasto continua registrado.',
  },
  'conversas.limite': {
    nivel: 'apoio',
    perfil: 'PESSOAL',
    texto:
      'Em dólar, somando o gasto do dia nesta conversa. Com 0 o assistente não responde aqui; para tirar o limite, ' +
      'escolha Sem limite.',
  },
  'conversas.memoria': {
    nivel: 'como-funciona',
    perfil: 'PESSOAL',
    titulo: 'Memória',
    frases: [
      'A cada resposta, o assistente lê as mensagens recentes desta conversa, e de nenhuma outra.',
      () =>
        `Passando de ${JANELA_MEMORIA.maximo} mensagens, ele resume as mais antigas e passa a ler as ` +
        `${JANELA_MEMORIA.minimo} mais recentes, mais o resumo.`,
      'Fatos são o que ele deve lembrar sempre, e "Sobre a pessoa" descreve a pessoa ou o grupo. Os dois vão em toda resposta.',
      'Recomeçar conversa, ou o comando LIMPAR no WhatsApp, recomeça o papo e apaga o resumo. Mensagens, fatos e o que se sabe sobre a pessoa continuam.',
      'Nenhuma mensagem sai do histórico: a busca no histórico antigo acha o que ficou de fora do resumo.',
    ],
    docs: { PESSOAL: 'Memória: mensagens recentes, resumo e histórico antigo' },
  },
  'conversas.usoLimite': {
    nivel: 'como-funciona',
    perfil: 'PESSOAL',
    titulo: 'Uso e limite',
    frases: [
      'O gasto é o custo das respostas desta conversa na Anthropic, em dólar, pelo preço de tabela.',
      'Sem limite é o padrão. Com um limite diário, o gasto do dia é conferido antes de cada resposta.',
      'Ao chegar no limite, o assistente avisa uma vez e só volta a responder no dia seguinte.',
      'Comandos e lembretes continuam funcionando. Para liberar antes, aumente o limite ou escolha Sem limite.',
    ],
    docs: { PESSOAL: 'Custos e limite diário' },
  },

  // --- Serviços (só existe no PESSOAL) ---
  'servicos.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'Serviço no lugar do agente',
    frases: [
      'A conversa com destino Serviço não passa pelo assistente: cada mensagem dela vai para o endereço do serviço.',
      'O corpo, em JSON, leva a conversa, o autor, o tipo, o texto e a hora da mensagem, com os cabeçalhos salvos.',
      () =>
        `O servidor espera até ${PRAZO_SERVICO.segundos} segundos pela resposta. Se a resposta trouxer um "reply", esse texto vai para ` +
        'a conversa.',
      'Se o serviço falhar, demorar ou responder sem "reply", nada é enviado e a falha fica no log do servidor.',
      'Serviço inativo não recebe nada.',
    ],
  },
  'servicos.url': {
    nivel: 'dica',
    rotulo: 'Endereço que recebe',
    texto: 'Endereço que recebe cada mensagem das conversas deste serviço, por POST em JSON. Prefira https://.',
  },
  'servicos.headers': {
    nivel: 'dica',
    rotulo: 'Cabeçalhos',
    texto:
      'Vão em todo POST, como a autenticação que o serviço pede. Os valores ficam ocultos na tela e fora dos logs, ' +
      'mas ficam guardados no banco de dados.',
  },
  'servicos.testar': {
    nivel: 'dica',
    rotulo: 'Testar envio',
    texto: 'Manda um ping para o endereço e os cabeçalhos do formulário, sem salvar, e mostra o que o serviço respondeu. Nada vai para o WhatsApp.',
  },

  // --- Números ---
  'numeros.pareamento': {
    nivel: 'como-funciona',
    titulo: 'Parear um celular',
    frases: [
      'O celular é pareado como aparelho conectado, como no WhatsApp Web, e continua funcionando normalmente.',
      'No celular: WhatsApp, Aparelhos conectados, Conectar um aparelho, e aponte para o QR do painel.',
      'Depois disso, tudo o que o número recebe e envia chega ao sistema.',
      'A conexão não é a oficial do WhatsApp e há risco de bloqueio do número. Por isso o sistema só responde, nunca começa conversa.',
      'Pareie os celulares aos poucos, um de cada vez.',
    ],
    docs: { ATENDIMENTO: 'Parear um celular' },
  },
  'numeros.conectarNovo': {
    nivel: 'dica',
    rotulo: 'Conectar novo',
    texto: 'Cria a conexão e mostra o QR para parear mais um celular como aparelho conectado.',
  },
  'numeros.principal': {
    nivel: 'dica',
    rotulo: 'Principal',
    texto:
      'O número desta instalação, definido no servidor. O estado do WhatsApp no topo é o dele, e ele não pode ser ' +
      'excluído.',
  },
  'numeros.comandos': {
    nivel: 'dica',
    perfil: 'ATENDIMENTO',
    rotulo: 'Comandos',
    texto:
      'O número de comandos: recebe os pedidos de tarefa da equipe e não atende clientes. O papel muda na ' +
      'configuração do número.',
  },
  'numeros.status': {
    nivel: 'dica',
    rotulo: 'Conexão',
    texto:
      'Conexão do celular com o WhatsApp. Conectado recebe e envia; desconectado precisa de Reconectar e de ler o QR ' +
      'de novo.',
  },
  'numeros.ativo': {
    nivel: 'dica',
    rotulo: 'Ativo',
    texto:
      'Número inativo continua pareado, mas o sistema ignora o que chega por ele. Desative em vez de excluir quando há ' +
      'conversas.',
  },
  'numeros.acoes': {
    nivel: 'dica',
    rotulo: 'Ações do número',
    texto:
      'Desconectar tira o sistema do celular, sem apagar nada. Desativar faz o sistema ignorar o número. Excluir apaga a ' +
      'conexão: só sem conversas e fora do principal.',
  },
  'numeros.apelido': {
    nivel: 'apoio',
    texto: 'Nome do celular no painel, como o nome de quem usa ou o setor. No atendimento, aparece também no aviso à equipe.',
  },

  // --- Custos (só existe no PESSOAL) ---
  'custos.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'De onde vêm os custos',
    frases: [
      'Cada resposta do assistente é cobrada pela Anthropic em dólar, pelo tamanho da conversa e pelo modelo do agente.',
      'Anotar fatos, escrever o resumo e buscar na web também custam. Áudio não: a transcrição é feita no servidor.',
      'Os valores são estimativas pelo preço de tabela; a fatura da Anthropic é a referência final.',
      'O limite diário de cada conversa fica em Conversas, Uso e limite. Atingido, o assistente avisa uma vez e volta no dia seguinte.',
    ],
    docs: { PESSOAL: 'Custos e limite diário' },
  },
  'custos.hoje': {
    nivel: 'dica',
    rotulo: 'Hoje',
    texto: 'Gasto desde a meia-noite, pela hora do servidor.',
  },
  'custos.semana': {
    nivel: 'dica',
    rotulo: 'Últimos 7 dias',
    texto: 'Gasto de hoje e dos 6 dias anteriores.',
  },
  'custos.mes': {
    nivel: 'dica',
    rotulo: 'Este mês',
    texto: 'Gasto desde o dia 1 deste mês.',
  },
  'custos.porModelo': {
    nivel: 'dica',
    rotulo: 'Por modelo',
    texto:
      'Entrada e saída são os tokens, pedaços de texto que o modelo lê e escreve. Buscas são as pesquisas na web, ' +
      'cobradas à parte.',
  },
  'custos.cache': {
    nivel: 'dica',
    rotulo: 'Cache de prompt',
    texto:
      'Instruções e memória repetidas ficam guardadas por alguns minutos: gravar custa um pouco mais que a entrada, ' +
      'e ler custa bem menos.',
  },

  // --- Atendimento: configuração do número ---
  'atendimento.config.modos': {
    nivel: 'como-funciona',
    titulo: 'Modos do número',
    frases: [
      'O modo vale para todas as conversas deste número. Em qualquer modo, a IA só fala em conversa no estado IA.',
    ],
    tabela: {
      colunas: ['Modo', 'O que acontece'],
      linhas: [
        ['IA pausada', 'A IA não responde; as mensagens do cliente e da equipe continuam guardadas. É o padrão de número novo.'],
        ['Sombra', 'Junta as mensagens seguidas do cliente num pedido à IA e mostra a resposta em Sugestões da IA, sem enviar nada.'],
        [
          'IA primeiro',
          () => `A IA responde depois de agrupar as mensagens do cliente (padrão de ${duracao(P.agrupamento_s)}).`,
        ],
        [
          'Equipe primeiro',
          () =>
            `A IA espera a carência (padrão de ${duracao(P.carencia_s)}); se a equipe responder nesse tempo, ela ` +
            'não fala.',
        ],
        ['Só fora do horário', 'Fora do horário comercial, como IA primeiro; dentro dele, a IA não fala.'],
      ],
    },
    docs: { ATENDIMENTO: 'Modos do número' },
  },
  'atendimento.config.paraEVolta': {
    nivel: 'como-funciona',
    titulo: 'Quando a IA para e volta',
    frases: [
      'Qualquer mensagem da equipe pelo celular passa a conversa para ela, e a IA para de responder.',
      () =>
        `Sem a equipe escrever por ${P.retorno_ia_min} min (o padrão), a próxima mensagem do cliente devolve a ` +
        'conversa à IA.',
      'Enquanto o cliente aguarda a equipe por transferência, esse tempo não devolve a conversa.',
      'Para devolver antes, use Devolver à IA no painel, ou mande #ia e o telefone do cliente no chat do celular consigo mesmo.',
      'Com #silenciar e o telefone, a IA para de responder a esse contato até alguém mudar o estado.',
    ],
    docs: { ATENDIMENTO: 'Quando a IA para e volta' },
  },
  'atendimento.config.modo': {
    nivel: 'dica',
    rotulo: 'Modo do atendimento',
    texto:
      'Define se a IA responde neste número e quando. O sombra e os modos com IA dependem da IA ' +
      'configurada no servidor.',
  },
  'atendimento.config.endpoint': {
    nivel: 'dica',
    rotulo: 'A IA',
    texto:
      'É a IA que escreve as respostas. A ligação com ela é feita no servidor, nunca no painel; ' +
      'enquanto ela não estiver configurada, a IA fica pausada.',
  },
  'atendimento.modo.desligado': {
    nivel: 'apoio',
    texto: 'IA pausada: a IA não responde; as mensagens do cliente e da equipe continuam guardadas. Nada é enviado.',
  },
  'atendimento.modo.sombra': {
    nivel: 'apoio',
    texto:
      'Sombra: as mensagens seguidas do cliente viram um pedido só à IA, e a resposta que ela daria aparece ' +
      'em Sugestões da IA, ao lado da resposta da equipe. Nada é enviado ao cliente.',
  },
  'atendimento.modo.ia_primeiro': {
    nivel: 'apoio',
    texto:
      'IA primeiro: a IA responde ao cliente logo depois do agrupamento, enquanto a conversa estiver com a IA. ' +
      'Quando a equipe escreve, a conversa passa para ela.',
  },
  'atendimento.modo.humano_primeiro': {
    nivel: 'apoio',
    texto: () =>
      `Equipe primeiro: a equipe tem a carência (padrão de ${duracao(P.carencia_s)}) para responder; se não ` +
      'responder, a IA responde.',
  },
  'atendimento.modo.so_fora_do_horario': {
    nivel: 'apoio',
    texto:
      'Só fora do horário: dentro do horário comercial a IA não responde; fora dele, responde como em IA primeiro.',
  },
  'atendimento.config.agrupamento': {
    nivel: 'apoio',
    texto: () =>
      'Espera este tempo depois da última mensagem do cliente antes de pedir a resposta à IA, para juntar as ' +
      `mensagens seguidas num pedido só. Padrão: ${P.agrupamento_s}.`,
  },
  'atendimento.config.carencia': {
    nivel: 'apoio',
    texto: () =>
      'Modo Equipe primeiro: quanto a equipe tem para responder antes da IA. ' +
      `Padrão: ${P.carencia_s} (${duracao(P.carencia_s)}).`,
  },
  'atendimento.config.retorno': {
    nivel: 'apoio',
    texto: () =>
      'Sem a equipe escrever por este tempo, a próxima mensagem do cliente devolve a conversa à IA (menos quando ' +
      `o cliente espera a equipe por transferência). Padrão: ${P.retorno_ia_min}.`,
  },
  'atendimento.config.maxHora': {
    nivel: 'apoio',
    texto: () =>
      'Somando as conversas deste número. Atingido, a conversa passa para a equipe, sem mensagem ao cliente. ' +
      `Padrão: ${P.max_respostas_hora}.`,
  },
  'atendimento.config.maxTurnos': {
    nivel: 'apoio',
    texto: () =>
      'Respostas da IA na conversa sem a equipe escrever. Atingido, a próxima mensagem do cliente passa a ' +
      `conversa para a equipe, sem perguntar à IA. Padrão: ${P.max_turnos_ia}.`,
  },
  'atendimento.config.alerta': {
    nivel: 'apoio',
    texto: () =>
      'Se ninguém responder ao cliente transferido, o grupo é avisado de novo depois deste tempo e do dobro (no ' +
      `máximo ${R.avisosPorTransferencia} avisos por transferência). Padrão: ${P.alerta_sem_resposta_min}.`,
  },
  'atendimento.config.mensagemTransferencia': {
    nivel: 'apoio',
    texto:
      'Enviada ao cliente quando a IA transfere a conversa sem mandar a mensagem dela, e quando o bot transfere ' +
      'por falhas seguidas ou respostas demais.',
  },
  'atendimento.config.horario': {
    nivel: 'apoio',
    texto:
      'A IA recebe em cada pedido se ele está dentro do horário. Dia sem faixas fica fora do horário; a faixa ' +
      'inclui o início e exclui o fim.',
  },
  'atendimento.config.fuso': {
    nivel: 'apoio',
    texto: 'O horário comercial e os feriados acima valem neste fuso.',
  },
  'atendimento.config.grupo': {
    nivel: 'dica',
    rotulo: 'Grupo interno da equipe',
    texto:
      'Grupo do WhatsApp em que a equipe recebe o aviso de cada transferência e os realertas. O celular deste número ' +
      'precisa estar no grupo.',
  },

  // --- Atendimento: número de comandos (spec 27) ---
  'atendimento.config.papel': {
    nivel: 'dica',
    rotulo: 'Papel do número',
    texto:
      'Comandos de tarefas recebe os pedidos de tarefa da equipe. Só um número pode ter esse papel, e só com a ' +
      'IA pausada.',
  },
  'atendimento.comandos.explicacao': {
    nivel: 'apoio',
    texto: 'Os celulares corporativos cadastrados já podem mandar pedidos. Outros telefones, só os da lista.',
  },
  'atendimento.comandos.autorizados': {
    nivel: 'apoio',
    texto: 'Com DDD, e com o DDI se não for do Brasil. Vale com ou sem o nono dígito. Até 100 telefones.',
  },
  'atendimento.comandos.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'Número de comandos',
    frases: [
      'Alguém da equipe manda o pedido em texto ou áudio, e a IA cria a tarefa e responde a confirmação.',
      'Mensagem de outro telefone é ignorada, sem resposta e sem chegar à IA.',
      'Imagem e documento não valem: o número responde que só entende texto e áudio.',
      'O texto do pedido não fica guardado, e a conversa não aparece nas conversas do atendimento.',
    ],
    docs: { ATENDIMENTO: 'Número de comandos (tarefas)' },
  },

  // --- Atendimento: IA na nuvem (spec 12, só com o provedor nuvem) ---
  'atendimento.config.provedor': {
    nivel: 'dica',
    rotulo: 'Quem responde',
    texto:
      'Escolhido no servidor para a instalação inteira; é a IA que responde as mensagens. ' +
      'Não muda pelo painel.',
  },
  'atendimento.nuvem.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'A IA',
    frases: [
      'A IA lê só a conversa do cliente com este número, as instruções e a base de conhecimento. Não consulta ' +
        'outros sistemas nem a internet.',
      'Ela não inventa preço, prazo nem política: o que não está na base, ela passa para a equipe.',
      'Também transfere quando o cliente pede para falar com alguém da equipe ou quando o pedido depende de dados dele, como pedido, ' +
        'boleto ou cadastro.',
      'Cada pedido tem um custo, somado por conversa e mostrado em reais. No limite do dia, a conversa passa para a equipe; ' +
        'no sombra, o pedido só não é feito.',
      'As mensagens dos clientes, as instruções e a base são enviadas à Anthropic, que fornece a IA, para gerar cada resposta.',
    ],
    docs: { ATENDIMENTO: 'IA na nuvem' },
  },
  'atendimento.nuvem.dados': {
    nivel: 'apoio',
    texto:
      'As mensagens dos clientes deste número, as instruções e a base de conhecimento são enviadas à ' +
      'Anthropic, que fornece a IA, para gerar as respostas.',
  },
  'atendimento.nuvem.instrucoes': {
    nivel: 'apoio',
    texto: () =>
      'Como a IA atende neste número: o tom, o que pode e o que não pode fazer, quando passar para a equipe. ' +
      `Até ${caracteresIa(LIMITES_IA.instrucoes)}.`,
  },
  'atendimento.nuvem.base': {
    nivel: 'apoio',
    texto: () =>
      'O que a IA sabe da empresa: produtos, preços, prazos, políticas e horário. Vai inteira em cada pedido, sem ' +
      `busca. Até ${caracteresIa(LIMITES_IA.base)}.`,
  },
  'atendimento.nuvem.modelo': {
    nivel: 'dica',
    rotulo: 'Modelo da IA',
    texto: 'O modelo que escreve as respostas deste número. Os maiores respondem melhor e custam mais por pedido.',
  },
  'atendimento.nuvem.custos': {
    nivel: 'apoio',
    texto:
      'Gasto da IA com as conversas deste número, em reais, pela cotação da ficha. Uma conversa que atinge o limite do dia não ' +
      'chama mais a IA até o dia seguinte.',
  },

  // --- Atendimento: lista e conversa ---
  'atendimento.estados': {
    nivel: 'como-funciona',
    titulo: 'Estados da conversa',
    frases: ['Cada conversa está num destes estados. O modo do número decide se e quando a IA fala no estado IA.'],
    tabela: {
      colunas: ['Estado', 'O que significa'],
      linhas: [
        [ROTULO_ESTADO.ia, 'A IA pode responder, conforme o modo do número.'],
        [ROTULO_ESTADO.humano, 'A equipe está cuidando; a IA não responde.'],
        [ROTULO_ESTADO.silenciada, 'A IA nunca responde a este contato (colega, fornecedor, contato bloqueado).'],
      ],
    },
    docs: { ATENDIMENTO: 'Estados da conversa' },
  },
  'atendimento.transferencia': {
    nivel: 'como-funciona',
    titulo: 'Transferência para a equipe',
    frases: [
      () =>
        'A conversa passa para a equipe quando a IA pede, depois de ' +
        `${R.falhasParaTransferir} falhas seguidas da IA ou de respostas demais dela sem a equipe.`,
      'O limite de respostas por hora do número e o cliente sem telefone identificado também transferem, sem mensagem ao cliente.',
      'Nos outros casos, o cliente recebe a mensagem da IA ou a mensagem de transferência do número.',
      () =>
        'A equipe é avisada no grupo interno e, sem resposta, recebe realertas, até ' +
        `${R.avisosPorTransferencia} avisos por transferência.`,
      'O cliente fica em Esperando a equipe até alguém responder, silenciar a conversa ou devolver à IA.',
    ],
    docs: { ATENDIMENTO: 'Transferência para um atendente' },
  },
  'atendimento.estado.ia': {
    nivel: 'dica',
    rotulo: ROTULO_ESTADO.ia,
    texto: 'A IA pode responder, conforme o modo do número. Uma mensagem da equipe passa a conversa para ela.',
  },
  'atendimento.estado.humano': {
    nivel: 'dica',
    rotulo: ROTULO_ESTADO.humano,
    texto:
      'A equipe está cuidando e a IA não responde. Volta à IA pelo tempo sem a equipe (fora de ' +
      'transferência), pelo painel ou por #ia.',
  },
  'atendimento.estado.silenciada': {
    nivel: 'dica',
    rotulo: ROTULO_ESTADO.silenciada,
    texto:
      'A IA nunca responde a este contato. Sai daqui pelo painel; contato bloqueado só sai desbloqueando, e vai para ' +
      'a equipe.',
  },
  'atendimento.silenciar': {
    nivel: 'dica',
    rotulo: 'Silenciar',
    texto:
      'A IA para de responder a este contato até alguém mudar o estado. Se o cliente aguardava a equipe, ele sai ' +
      'da fila.',
  },
  'atendimento.envio.apoio': {
    nivel: 'apoio',
    texto: 'A mensagem sai pelo celular do número, e a conversa passa para a equipe.',
  },
  'atendimento.bloquear': {
    nivel: 'dica',
    rotulo: 'Bloquear contato',
    texto:
      'Silencia o contato neste número de vez: a IA nunca o atende e as mensagens continuam registradas. Ao ' +
      'desbloquear, a conversa fica com a equipe.',
  },

  // --- Atendimento: visão geral (spec 14) ---
  'indicadores.comoFunciona': {
    nivel: 'como-funciona',
    perfil: 'ATENDIMENTO',
    titulo: 'Como os números são contados',
    frases: [
      'Uma rodada são as mensagens seguidas do cliente até a próxima resposta. O tempo conta da primeira mensagem. Rodada sem resposta conta como sem resposta, menos se a IA decidiu não responder.',
      'Resolvida pela IA é a conversa que a IA respondeu sem passar para a equipe; a taxa conta só os números com a IA respondendo (IA pausada e sombra ficam de fora).',
      'Passagem para a equipe é só quando a IA ou o sistema passa a conversa; a equipe assumir ou escrever por conta própria não conta.',
      'Esperando a equipe é a conversa passada para a equipe e sem resposta dela: o mesmo número do menu e do Início. Sem resposta agora é outro: a última mensagem é do cliente.',
      'Mediana é o tempo do meio: metade foi mais rápida. O p90 mostra os casos ruins: 9 em cada 10 foram mais rápidos que ele.',
      () =>
        `O período vai até ${L.periodoMaxDias} dias e é comparado com o mesmo número de dias logo antes. ` +
        `A saúde e quem está sem resposta se atualizam a cada ${INTERVALO_INDICADORES_MS / 1000} segundos.`,
    ],
    docs: { ATENDIMENTO: 'Visão geral' },
  },
  'indicadores.conversas': {
    nivel: 'dica',
    perfil: 'ATENDIMENTO',
    rotulo: 'Conversas atendidas',
    texto: 'Conversas em que o cliente mandou pelo menos uma mensagem no período, em qualquer número.',
  },
  'indicadores.resolvidas': {
    nivel: 'dica',
    perfil: 'ATENDIMENTO',
    rotulo: 'Resolvidas pela IA',
    texto:
      'Parte das conversas com a IA ligada que a IA respondeu sem passar para a equipe e sem ela escrever no período.',
  },
  'indicadores.primeiraResposta': {
    nivel: 'dica',
    perfil: 'ATENDIMENTO',
    rotulo: 'Primeira resposta',
    texto:
      'Mediana do tempo entre a primeira mensagem de cada rodada do cliente e a resposta, da IA ou da equipe.',
  },
  'indicadores.esperaTransferencia': {
    nivel: 'dica',
    perfil: 'ATENDIMENTO',
    rotulo: 'Espera depois da transferência',
    texto:
      'Mediana do tempo entre a IA passar a conversa para a equipe e a primeira mensagem dela. As sem resposta contam à parte.',
  },
  'indicadores.semResposta': {
    nivel: 'dica',
    perfil: 'ATENDIMENTO',
    rotulo: 'Sem resposta agora',
    texto: () =>
      `Clientes sem resposta há mais de ${L.semRespostaMin} min: a última mensagem é deles, ou a IA passou a ` +
      'conversa e a equipe não escreveu. Não é "Esperando a equipe".',
  },

  // --- Atendimento: sombra ---
  'sombra.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'Sugestões da IA',
    frases: [
      'No modo sombra, as mensagens seguidas do cliente viram um pedido só à IA, como se ela fosse responder.',
      'Conversa silenciada não gera pedido; com a equipe cuidando, gera, para comparar com o que ela respondeu.',
      'A resposta aparece aqui, ao lado do que a equipe respondeu de verdade. Nada é enviado ao cliente.',
      'A equipe continua atendendo pelo celular, como sempre.',
      'Avalie as sugestões para medir a qualidade antes de ligar um modo com IA no número.',
    ],
    docs: { ATENDIMENTO: 'Sugestões da IA' },
  },
  'sombra.avaliacao': {
    nivel: 'dica',
    rotulo: 'Avaliação',
    texto:
      'Compare o que a IA faria com o que a equipe respondeu e marque boa, aceitável ou ruim. A nota é ' +
      'opcional e vai junto.',
  },

  // --- Atendimento: aguardando atendente ---
  'envios.ritmo.apoio': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto: () =>
      `Cada envio espera um tempo aleatório entre o mínimo e o máximo. Nada sai fora da janela, e o número envia até ${LIMITES_ENVIO.porNumeroPorDia} por dia.`,
  },
  'envios.comoFunciona': {
    nivel: 'como-funciona',
    perfil: 'ATENDIMENTO',
    titulo: 'Como o envio em massa funciona',
    frases: [
      'A lista é conferida antes: telefones do Brasil, sem repetidos, e os números do próprio bot ficam de fora.',
      'O sistema envia um telefone por vez, esperando um tempo aleatório entre os envios, só dentro da janela de horário.',
      'Quem não tem WhatsApp, está bloqueado ou silenciado neste número é pulado.',
      'Se o número desconectar ou cinco envios falharem seguidos, o envio pausa sozinho.',
      'Envio com resultado incerto nunca é refeito: confira no celular.',
    ],
    docs: { ATENDIMENTO: 'Envio em massa' },
  },
  'aguardando.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'Como a fila esvazia',
    frases: [
      'Entra na fila o cliente que a IA ou o sistema passou para a equipe.',
      'Sai quando a equipe escreve para ele pelo celular.',
      'Sai também quando alguém silencia a conversa, bloqueia o contato ou devolve à IA, no painel ou pelos comandos #silenciar e #ia.',
      'O tempo sem a equipe não tira ninguém da fila.',
    ],
    docs: { ATENDIMENTO: 'Aguardando atendente' },
  },
  'aguardando.tempo': {
    nivel: 'dica',
    rotulo: 'Tempo esperando',
    texto: () =>
      'Minutos desde que a conversa passou para a equipe, recalculados a cada ' +
      `${INTERVALO_ATENDIMENTO_MS / 1000} segundos.`,
  },
  'aguardando.realerta': {
    nivel: 'dica',
    rotulo: 'Realertas',
    texto: () =>
      'Sem resposta ao cliente, o grupo interno é avisado de novo depois do tempo configurado no número e do dobro, ' +
      `até ${R.avisosPorTransferencia} avisos.`,
  },

  // --- Acesso ao painel (spec 13) ---
  'acesso.soLeitura': {
    nivel: 'dica',
    rotulo: 'Só leitura',
    texto: 'Você pode ver, mas não alterar. Fale com o administrador.',
  },
  'login.usuario': {
    nivel: 'apoio',
    texto: 'O usuário que o administrador cadastrou para você. O dono do painel também entra com o usuário e a senha dele.',
  },
  'senha.regras': {
    nivel: 'apoio',
    texto: () =>
      `De ${LIMITES_SENHA.minimo} a ${LIMITES_SENHA.maximo} caracteres, diferente do seu login e da senha atual. ` +
      'As outras sessões abertas com a senha antiga são encerradas.',
  },
  'usuarios.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'Usuários e permissões',
    frases: [
      'Cada usuário entra com o próprio login e vê só as funções que você liberar, uma a uma.',
      'Só o administrador cadastra usuários, vê a auditoria e passa para o outro painel.',
      'As mudanças valem no próximo clique do usuário, sem ele precisar entrar de novo.',
    ],
    tabela: {
      colunas: ['Nível', 'O que permite'],
      linhas: [
        ['Nenhum', 'A função some do menu e o servidor recusa o acesso. É o padrão de usuário novo.'],
        ['Ver', 'Abre as telas da função sem os botões de alteração.'],
        ['Editar', 'Tudo o que ver permite, mais criar, alterar e apagar.'],
      ],
    },
  },
  'usuarios.grade': {
    nivel: 'dica',
    rotulo: 'Permissões',
    texto:
      'Nenhum esconde a função, ver mostra sem deixar alterar e editar libera as alterações. Funções de outro painel ' +
      'não aparecem aqui.',
  },
  'usuarios.ativo': {
    nivel: 'dica',
    rotulo: 'Ativo',
    texto:
      'Desativado, o usuário não entra mais e as sessões abertas dele caem no próximo clique. O cadastro e a ' +
      'auditoria ficam.',
  },
  'usuarios.redefinir': {
    nivel: 'dica',
    rotulo: 'Redefinir a senha',
    texto:
      'Gera uma senha provisória e encerra as sessões abertas do usuário. Você nunca vê a senha que ele escolheu.',
  },
  'usuarios.senhaProvisoria': {
    nivel: 'apoio',
    texto:
      'Mostrada só agora: copie e entregue ao usuário. No primeiro acesso ele cria a própria senha, e esta deixa de ' +
      'valer.',
  },
  'usuarios.funcao.numeros': {
    nivel: 'apoio',
    texto: 'A lista e o status dos números. Editar inclui conectar pelo QR, desconectar, renomear e excluir.',
  },
  'usuarios.funcao.conversas': {
    nivel: 'apoio',
    perfil: 'PESSOAL',
    texto:
      'As conversas, com as mensagens, a memória e o gasto. Editar inclui autorizar, mudar o destino e o limite, ' +
      'limpar e apagar.',
  },
  // Spec 29: a mesma função no ATENDIMENTO, ao lado do menu Atendimento
  'usuarios.funcao.conversas_tecnico': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'A visão técnica das conversas: autorização, mensagens, memória e gasto. O dia a dia com o cliente fica em ' +
      'Conversas do atendimento. Editar inclui autorizar, o limite, limpar e apagar.',
  },
  'usuarios.funcao.agentes': {
    nivel: 'apoio',
    perfil: 'PESSOAL',
    texto: 'Os agentes e as instruções deles. Editar inclui criar, alterar, duplicar, desativar e apagar.',
  },
  'usuarios.funcao.servicos': {
    nivel: 'apoio',
    perfil: 'PESSOAL',
    texto:
      'Os serviços externos que recebem mensagens. Quem só vê não recebe os valores dos cabeçalhos. Editar inclui ' +
      'criar, alterar, testar e apagar.',
  },
  'usuarios.funcao.custos': {
    nivel: 'apoio',
    perfil: 'PESSOAL',
    texto: 'O gasto com a IA por dia, conversa, agente e modelo. Só tem o nível ver.',
  },
  'usuarios.funcao.admins_whatsapp': {
    nivel: 'apoio',
    perfil: 'PESSOAL',
    texto: 'Quem pode usar os comandos nos grupos do WhatsApp. Por enquanto só pela API, sem tela no painel.',
  },
  'usuarios.funcao.atendimento_indicadores': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'A visão geral: volume, tempos, transferências, quem está sem resposta e a saúde do sistema, com a exportação ' +
      'em CSV. Só tem o nível ver.',
  },
  'usuarios.funcao.atendimento_conversas': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'As conversas dos clientes, com o histórico e os eventos. Editar inclui devolver à IA, passar ao colaborador e ' +
      'silenciar.',
  },
  'usuarios.funcao.atendimento_fila': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto: 'Os clientes que aguardam um colaborador, com o tempo de espera. Só tem o nível ver.',
  },
  'usuarios.funcao.atendimento_sombra': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto: 'O que a empresa responderia no modo sombra, com o resumo. Editar inclui avaliar as sugestões.',
  },
  'usuarios.funcao.atendimento_config': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto: 'O modo, o horário, os limites e o grupo interno de cada número. Editar inclui salvar a configuração.',
  },
  'usuarios.funcao.atendimento_bloqueios': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto: 'Os contatos bloqueados em cada número. Editar inclui bloquear e desbloquear.',
  },
  'usuarios.funcao.atendimento_envio': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto: 'Escrever ao cliente pelo número da conversa, como o colaborador faria no celular. Só tem o nível editar.',
  },
  'usuarios.funcao.atendimento_envio_massa': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'Enviar a mesma mensagem a uma lista de telefones pelo número da empresa. Ver mostra os envios; editar cria, pausa, retoma e cancela.',
  },
  'usuarios.funcao.atendimento_exclusao': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto: 'Apagar tudo o que o painel guarda de um cliente num número, a pedido dele (LGPD). Só tem o nível editar.',
  },
  'usuarios.funcao.cliente_config': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'Configurar a IA no painel do cliente: o que ela sabe, o horário e como responde. É a única parte da configuração que o cliente muda sozinho; o resto fica com a equipe.',
  },
  'usuarios.funcao.cliente_equipe': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'A Equipe no painel do cliente: convidar, mudar o perfil (Recepção ou Gestão), desativar e gerar senha nova para as pessoas do cliente. Só o responsável da conta tem; nunca vale para funções técnicas.',
  },
  'usuarios.funcao.agenda': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'O calendário da Agenda no painel do cliente: ver os horários marcados, e, com editar, marcar, mover, cancelar, confirmar presença, marcar atendido ou falta, aprovar pendentes e bloquear horários.',
  },
  'usuarios.funcao.atendimento_integracao': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'A aba Integração da Documentação, para quem implementa o sistema da empresa: o contrato, a configuração e os ' +
      'últimos erros. Editar inclui testar a integração.',
  },

  'usuarios.funcao.atendimento_assistente': {
    nivel: 'apoio',
    perfil: 'ATENDIMENTO',
    texto:
      'A aba Pergunte à IA da Documentação: responde a perguntas técnicas consultando logs, números e pedidos ao ' +
      'gateway. Só lê, não altera nada. Só tem o nível ver, que inclui perguntar.',
  },

  'usuarios.funcao.logs': {
    nivel: 'apoio',
    texto: 'Os logs do servidor: erros, avisos e o que ele registrou nos últimos 7 dias. Só tem o nível ver.',
  },

  // --- Documentação: aba Integração (spec 17, só no ATENDIMENTO) ---
  'docs.integracao.comoFunciona': {
    nivel: 'como-funciona',
    perfil: 'ATENDIMENTO',
    titulo: 'A integração com o sistema da empresa',
    frases: [
      'O atendimento chama o sistema da empresa a cada pedido de resposta, pelo contrato desta página.',
      'A configuração é do servidor e só aparece aqui: o valor da credencial nunca é mostrado.',
      'Os últimos erros mostram o que falhou em cada chamada, sem nenhum dado do cliente.',
      'O teste manda uma mensagem fictícia em modo sombra: não chega a nenhum cliente.',
    ],
    docs: { ATENDIMENTO: 'Integração técnica' },
  },
  'docs.assistente.comoFunciona': {
    nivel: 'como-funciona',
    perfil: 'ATENDIMENTO',
    titulo: 'A assistente técnica com IA',
    frases: [
      'Pergunte em português sobre um problema de funcionamento ou de integração; a IA consulta os logs, o estado dos números e os pedidos ao gateway.',
      'Ela só lê: não muda configuração, não reinicia nada e não envia mensagem.',
      'Toda resposta termina com as fontes consultadas, também listadas em Detalhes técnicos.',
      'Senhas, chaves e tokens aparecem como ***. As conversas ficam guardadas por 90 dias, e cada pessoa vê só as suas.',
    ],
    docs: { ATENDIMENTO: 'Integração técnica' },
  },
  'docs.integracao.teste': {
    nivel: 'apoio',
    texto: () =>
      'O teste vai em modo sombra, com uma mensagem fictícia: não chega a nenhum cliente nem entra em nenhuma ' +
      `conversa. Espera até ${PRAZO_TESTE_INTEGRACAO_S} segundos (no gateway, também pelo retorno), um teste por vez.`,
  },
  'auditoria.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'O que fica registrado',
    frases: [
      'Cada alteração feita no painel, por você ou por um usuário, vira uma linha aqui, mesmo quando o servidor recusa.',
      'A linha diz quem, quando, a ação, o item alterado e o resultado.',
      'O conteúdo enviado não é guardado: nem senhas, nem textos, nem telefones de contatos.',
    ],
  },
  'logs.comoFunciona': {
    nivel: 'como-funciona',
    titulo: 'O que aparece aqui',
    frases: [
      'Os registros que o servidor desta instalação escreve, de informação para cima, guardados por 7 dias.',
      'Telefones e textos de mensagem aparecem como o servidor os escreveu; senhas, chaves e tokens são trocados por ***.',
      'Clique numa linha para ver a mensagem inteira e o detalhe do erro, com o botão Copiar.',
      `Atualizar sozinho refaz a consulta a cada ${INTERVALO_LOGS_MS / 1000} segundos e pausa quando a aba fica oculta.`,
    ],
  },
} satisfies Record<string, EntradaAjuda>;

export type ChaveAjuda = keyof typeof TEXTOS;

export function ehChaveAjuda(chave: string): chave is ChaveAjuda {
  return Object.prototype.hasOwnProperty.call(TEXTOS, chave);
}

export function textoDe(texto: Texto): string {
  return typeof texto === 'function' ? texto() : texto;
}

// A entrada da chave; chave desconhecida é erro de programação, avisado no console sem quebrar a tela.
export function entradaAjuda(chave: string): EntradaAjuda | null {
  if (ehChaveAjuda(chave)) return TEXTOS[chave];
  console.error(`Ajuda: chave desconhecida "${chave}"`);
  return null;
}

// "Modos do número" vira "modos-do-numero": o id que a Documentação dá a cada título do guia.
export function ancoraDoTitulo(titulo: string): string {
  return titulo
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
}

// Spec 38, D10: o vocabulário do painel, na Documentação e no topo da aba Conexão.
export const GLOSSARIO: [string, string][] = [
  ['Ativo/Inativo', 'Se o número está recebendo mensagens ou não.'],
  ['Conexão', 'Se o celular está ligado ao WhatsApp.'],
  ['Modo', 'Quem responde ao cliente neste número.'],
  ['Silenciar', 'Vale para uma conversa.'],
  ['Bloquear', 'Vale para um contato, sempre.'],
  ['Número', 'O celular conectado.'],
  ['Estado', 'Só para conversa: IA, equipe ou silenciada.'],
];
