package br.com.confirmia.assistente.base.seguranca;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import br.com.confirmia.assistente.base.config.Perfil;

/**
 * O catálogo de permissões do permissoes.py, inteiro: todas as funções (com rótulos por perfil, níveis, perfis e rotas),
 * mesmo as de rotas que o Java ainda não portou, porque a grade do painel e o /api/eu mostram todas (D2 da spec 04).
 * Os dados vêm do Python (conferidos pelo teste contra o JSON extraído de lá). Quem decide a permissão é
 * {@link Permissoes}.
 */
public final class CatalogoDePermissoes {

	public static final String VER = "ver";
	public static final String EDITAR = "editar";
	public static final String LIVRE = "livre";
	/** A função dos logs do servidor: mistura clientes e só o cliente da instalação a usa (F2b, D11). */
	public static final String FUNCAO_LOGS = "logs";
	public static final String MASTER = "master";
	/** As rotas da equipe Deu Retorno (F4b, D12): só a sessão da equipe, e sem acesso a um cliente; o usuário do painel e a sessão de acesso recebem {@code 403 "master"}. */
	public static final String EQUIPE = "equipe";
	/** Do menor para o maior: editar inclui ver. */
	public static final List<String> NIVEIS = List.of(VER, EDITAR);

	private static final List<String> AMBOS = List.of(Perfil.PESSOAL, Perfil.ATENDIMENTO);
	private static final List<String> PESSOAL_SO = List.of(Perfil.PESSOAL);
	private static final List<String> ATENDIMENTO_SO = List.of(Perfil.ATENDIMENTO);

	/** Método e rota-modelo, como o Python (ex.: GET /api/usuarios/{id}). */
	public record Rota(String metodo, String caminho) {

		@Override
		public String toString() {
			return metodo + " " + caminho;
		}
	}

	public record Funcao(String nome, String rotulo, List<String> perfis, List<Rota> ver, List<Rota> editar, String modulo,
			Map<String, String> rotuloPorPerfil) {

		public String rotuloNo(String perfil) {
			return rotuloPorPerfil.getOrDefault(perfil, rotulo);
		}

		/** Os níveis que dá para conceder: ver só se há rota de ver, editar só se há rota de editar. */
		public List<String> niveis() {
			var niveis = new ArrayList<String>();
			if (!ver.isEmpty()) {
				niveis.add(VER);
			}
			if (!editar.isEmpty()) {
				niveis.add(EDITAR);
			}
			return niveis;
		}
	}

	/** função -> definição, na ordem do permissoes.py. */
	public static final Map<String, Funcao> FUNCOES;
	/** Qualquer sessão: o topo do painel, o que as telas usam para montar os campos, quem está logado e a troca de senha. */
	public static final Set<Rota> LIVRES;
	/** Só a sessão do dono (o membro {@code dono} da equipe, sub = "e:id"). */
	public static final Set<Rota> SO_MASTER;
	/** Só a sessão da equipe sem acesso a um cliente (spec F4, F4b, D12). */
	public static final Set<Rota> SO_EQUIPE;
	/** No ATENDIMENTO o destino de toda conversa é o módulo: estas ficam só com o dono, mesmo com editar em conversas. */
	public static final Set<Rota> SO_MASTER_NO_ATENDIMENTO;
	/** Spec P, D8: para usuário de cliente que não é o da instalação, só a equipe (o dono da sessão) alcança estas operações de número: {@code 403 "master"}. */
	public static final Set<Rota> SO_EQUIPE_FORA_DA_INSTALACAO;
	/** Com trocar_senha = 1, o usuário só alcança estas. */
	public static final Set<Rota> DURANTE_TROCA_DE_SENHA;
	/** Fora da sessão do painel: o webhook, o login, os arquivos do painel e o ping. */
	public static final Set<Rota> SEM_SESSAO;
	/** (método, rota) -> função, nível; LIVRE e MASTER para as de qualquer sessão e só do dono. */
	private static final Map<Rota, String[]> INDICE = new LinkedHashMap<>();

	static {
		var funcoes = new LinkedHashMap<String, Funcao>();
		adicionar(funcoes, "numeros", "Números", AMBOS, null, Map.of(),
				rotas(
						"GET /api/numeros", "GET /api/numeros/{id}/status"),
				rotas(
						"GET /api/numeros/{id}/qr", "POST /api/numeros", "POST /api/numeros/conectar-novo", "PATCH /api/numeros/{id}",
						"POST /api/numeros/{id}/sincronizar-webhook", "POST /api/numeros/{id}/desconectar",
						"POST /api/numeros/{id}/reconectar", "DELETE /api/numeros/{id}"));
		adicionar(funcoes, "conversas", "Conversas", AMBOS, null, Map.of("ATENDIMENTO", "Conversas (técnico)"),
				rotas(
						"GET /api/conversas", "GET /api/conversas/{id}", "GET /api/conversas/{id}/mensagens",
						"GET /api/conversas/{id}/fatos", "GET /api/conversas/{id}/perfil", "GET /api/conversas/{id}/resumo",
						"GET /api/conversas/{id}/custos", "GET /api/agentes/{id}/conversas"),
				rotas(
						"POST /api/conversas", "PUT /api/conversas/{id}", "DELETE /api/conversas/{id}",
						"PUT /api/conversas/{id}/destino", "POST /api/conversas/{id}/limpar", "POST /api/conversas/{id}/fatos",
						"DELETE /api/conversas/{id}/fatos/{fato_id}", "PUT /api/conversas/{id}/perfil",
						"PUT /api/conversas/{id}/resumo", "DELETE /api/conversas/{id}/resumo"));
		adicionar(funcoes, "agentes", "Agentes", PESSOAL_SO, null, Map.of(),
				rotas(
						"GET /api/agentes", "GET /api/agentes/{id}"),
				rotas(
						"POST /api/agentes", "PUT /api/agentes/{id}", "DELETE /api/agentes/{id}", "POST /api/agentes/{id}/duplicar"));
		adicionar(funcoes, "servicos", "Serviços", PESSOAL_SO, null, Map.of(),
				rotas(
						"GET /api/servicos", "GET /api/servicos/{id}"),
				rotas(
						"POST /api/servicos", "PUT /api/servicos/{id}", "DELETE /api/servicos/{id}", "POST /api/servicos/{id}/testar",
						"POST /api/servicos/testar"));
		adicionar(funcoes, "custos", "Custos", PESSOAL_SO, null, Map.of(),
				rotas(
						"GET /api/custos"),
				rotas());
		adicionar(funcoes, "admins_whatsapp", "Admins do WhatsApp", PESSOAL_SO, null, Map.of(),
				rotas(
						"GET /api/admins"),
				rotas(
						"POST /api/admins", "DELETE /api/admins/{jid}"));
		adicionar(funcoes, "atendimento_indicadores", "Visão geral do atendimento", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/atendimento/indicadores", "GET /api/atendimento/indicadores/sem-resposta",
						"GET /api/atendimento/indicadores.csv", "GET /api/cliente/inicio", "GET /api/cliente/indicadores", "GET /api/cliente/indicadores.csv",
						"GET /api/cliente/indicadores/por-atendente", "GET /api/cliente/indicadores/agenda"),
				rotas());
		adicionar(funcoes, "atendimento_conversas", "Conversas do atendimento", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/atendimento/conversas", "GET /api/atendimento/conversas/{conversa_id}",
						"GET /api/atendimento/conversas/{conversa_id}/mensagens",
						"GET /api/atendimento/conversas/{conversa_id}/mensagens/{mensagem_id}/imagem",
						"GET /api/atendimento/conversas/{conversa_id}/memoria"),
				rotas(
						"POST /api/atendimento/conversas/{conversa_id}/estado",
						"PUT /api/atendimento/conversas/{conversa_id}/configuracao",
						"PUT /api/atendimento/conversas/{conversa_id}/memoria", "DELETE /api/atendimento/conversas/{conversa_id}/memoria",
						"POST /api/atendimento/conversas/{conversa_id}/memoria/fatos",
						"PUT /api/atendimento/conversas/{conversa_id}/memoria/fatos/{fato_id}",
						"DELETE /api/atendimento/conversas/{conversa_id}/memoria/fatos/{fato_id}"));
		adicionar(funcoes, "atendimento_envio", "Enviar mensagem ao cliente", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(),
				rotas(
						"POST /api/atendimento/conversas/{conversa_id}/mensagens"));
		adicionar(funcoes, "atendimento_envio_massa", "Envio em massa", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/atendimento/envios", "GET /api/atendimento/envios/{id}"),
				rotas(
						"POST /api/atendimento/envios/previa", "POST /api/atendimento/envios",
						"POST /api/atendimento/envios/{id}/pausar", "POST /api/atendimento/envios/{id}/retomar",
						"POST /api/atendimento/envios/{id}/cancelar"));
		adicionar(funcoes, "atendimento_fila", "Aguardando atendente", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/atendimento/aguardando"),
				rotas());
		adicionar(funcoes, "atendimento_sombra", "Sugestões da IA", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/atendimento/sugestoes", "GET /api/atendimento/sugestoes/resumo"),
				rotas(
						"POST /api/atendimento/sugestoes/{pedido_id}/avaliacao"));
		adicionar(funcoes, "atendimento_config", "Configuração do número", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/atendimento/numeros/{numero_id}/config", "GET /api/atendimento/numeros/{numero_id}/grupos",
						"GET /api/atendimento/numeros/{numero_id}/custos", "GET /api/atendimento/comandos",
						"GET /api/atendimento/modos", "GET /api/atendimento/numeros/resumo",
						"GET /api/atendimento/numeros/{numero_id}/retomada", "GET /api/atendimento/nichos",
						"GET /api/atendimento/numeros/{numero_id}/contexto", "GET /api/atendimento/numeros/{numero_id}/agente"),
				rotas(
						"PUT /api/atendimento/numeros/{numero_id}/config", "PUT /api/atendimento/numeros/{numero_id}/retomada",
						"POST /api/atendimento/numeros/{numero_id}/modelo", "POST /api/atendimento/numeros/{numero_id}/agente/aplicar"));
		// Spec P, P2 (D6): o que o cliente configura sozinho (instruções, horário, como a IA responde). Não é o config técnico: o PUT estreito grava só os campos da D6
		adicionar(funcoes, "cliente_config", "Configurar a IA", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/cliente/atendimento/{numero_id}", "GET /api/atendimento/numeros/{numero_id}/memoria",
						"GET /api/cliente/agenda/configuracao",
						// Spec AG7: os grupos do número, os avisos e os telefones do dono
						"GET /api/cliente/agenda/numeros/{numero_id}/grupos", "GET /api/cliente/agenda/numeros/{numero_id}/grupo",
						"GET /api/cliente/agenda/avisos"),
				rotas(
						"PUT /api/cliente/atendimento/{numero_id}", "POST /api/cliente/atendimento/{numero_id}/copiar-de/{origem_id}",
						"POST /api/cliente/primeiros-passos", "PUT /api/atendimento/numeros/{numero_id}/memoria",
						// Spec AG2 (DAG2.2): configurar a agenda é cliente_config; a função de painel "agenda" (AG3) cobre o calendário
						"PUT /api/cliente/agenda/configuracao", "POST /api/cliente/agenda/recursos", "PUT /api/cliente/agenda/recursos/{id}",
						"POST /api/cliente/agenda/servicos", "PUT /api/cliente/agenda/servicos/{id}", "POST /api/cliente/agenda/servicos/sugestao",
						"POST /api/cliente/agenda/ligar", "POST /api/cliente/agenda/desligar",
						"PUT /api/cliente/agenda/numeros/{numero_id}/grupo", "PUT /api/cliente/agenda/avisos", "POST /api/cliente/agenda/avisos/telefones",
						"PUT /api/cliente/agenda/avisos/telefones/{id}", "DELETE /api/cliente/agenda/avisos/telefones/{id}"));
		// Spec AG3 (DAG3.1): o calendário da agenda. Ver = as leituras; editar = marcar, mover, cancelar, as mudanças de situação e os bloqueios. Configurar a agenda segue em cliente_config (AG2)
		adicionar(funcoes, "agenda", "Agenda", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/cliente/agenda", "GET /api/cliente/agenda/compromissos", "GET /api/cliente/agenda/bloqueios",
						"GET /api/cliente/agenda/horarios", "GET /api/cliente/agenda/hoje", "GET /api/cliente/agenda/faltas",
						// Spec AG8: a situação da agenda (ficha da equipe) e o uso da IA na agenda (só a sessão de acesso da equipe; para o cliente, 403)
						"GET /api/cliente/agenda/situacao", "GET /api/cliente/agenda/uso-da-ia",
						// Spec AG6: a lista de espera
						"GET /api/cliente/agenda/espera"),
				rotas(
						"POST /api/cliente/agenda/compromissos/previa", "POST /api/cliente/agenda/compromissos",
						"POST /api/cliente/agenda/compromissos/{id}/mover", "POST /api/cliente/agenda/compromissos/{id}/cancelar",
						"POST /api/cliente/agenda/compromissos/{id}/aprovar", "POST /api/cliente/agenda/compromissos/{id}/confirmar",
						"POST /api/cliente/agenda/compromissos/{id}/atendido", "POST /api/cliente/agenda/compromissos/{id}/falta",
						"POST /api/cliente/agenda/bloqueios/previa", "POST /api/cliente/agenda/bloqueios", "DELETE /api/cliente/agenda/bloqueios/{id}",
						"POST /api/cliente/agenda/espera", "DELETE /api/cliente/agenda/espera/{id}"));
		// Spec P, P4 (D16): a equipe da clínica. Só o responsável da conta recebe (os perfis prontos Recepção e Gestão não têm); o painel mostra "Equipe" só a quem tem
		adicionar(funcoes, "cliente_equipe", "Equipe do cliente", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/cliente/usuarios"),
				rotas(
						"POST /api/cliente/usuarios", "PUT /api/cliente/usuarios/{id}", "POST /api/cliente/usuarios/{id}/senha",
						"POST /api/cliente/usuarios/{id}/convite", "DELETE /api/cliente/usuarios/{id}/convite"));
		adicionar(funcoes, "atendimento_bloqueios", "Bloqueios", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/atendimento/numeros/{numero_id}/bloqueios",
						"GET /api/atendimento/numeros/{numero_id}/ignorados"),
				rotas(
						"POST /api/atendimento/numeros/{numero_id}/bloqueios",
						"DELETE /api/atendimento/numeros/{numero_id}/bloqueios/{jid}",
						"POST /api/atendimento/numeros/{numero_id}/ignorados",
						"DELETE /api/atendimento/numeros/{numero_id}/ignorados/{contato}"));
		adicionar(funcoes, "atendimento_exclusao", "Exclusão de dados (LGPD)", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(),
				rotas(
						"DELETE /api/atendimento/contatos/{numero_id}/{jid}"));
		adicionar(funcoes, "atendimento_integracao", "Integração técnica", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/docs/integracao", "GET /api/atendimento/integracao"),
				rotas(
						"POST /api/atendimento/integracao/testar"));
		adicionar(funcoes, "atendimento_assistente", "Assistente técnica", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/atendimento/assistente", "GET /api/atendimento/assistente/fios",
						"GET /api/atendimento/assistente/fios/{fio_id}", "POST /api/atendimento/assistente/perguntar"),
				rotas());
		adicionar(funcoes, "cliente_relatorio", "Relatórios do atendimento", ATENDIMENTO_SO, "atendimento", Map.of(),
				rotas(
						"GET /api/cliente/relatorios", "GET /api/cliente/relatorios/previa", "GET /api/cliente/relatorios/config",
						"GET /api/cliente/relatorios/{id}"),
				rotas(
						"POST /api/cliente/relatorios", "PUT /api/cliente/relatorios/config"));
		adicionar(funcoes, "logs", "Logs", AMBOS, null, Map.of(),
				rotas(
						"GET /api/logs", "GET /api/logs/origens"),
				rotas());
		FUNCOES = Collections.unmodifiableMap(funcoes);
		LIVRES = conjunto(
				"GET /api/docs", "GET /api/eu", "GET /api/opcoes", "GET /api/status", "POST /api/auth/renovar",
				"POST /api/auth/senha", "GET /api/cliente/painel", "GET /api/conta", "GET /api/conta/aceites", "POST /api/conta/aceites",
				"GET /api/conta/situacao", "GET /api/conta/ativacao", "PUT /api/conta/ativacao", "POST /api/conta/ativacao/enviar",
				// Spec P, P3: o uso, o nome e o logo do cliente (qualquer usuário dele; o PUT confere o responsável no código)
				"GET /api/cliente/uso", "GET /api/cliente/identidade", "PUT /api/cliente/identidade", "GET /api/cliente/identidade/logo",
				// Spec P1: desistir de um número que nunca conectou (o responsável, conferido no código) e trocar o próprio nome
				"DELETE /api/cliente/numeros/{id}", "PUT /api/conta/nome",
				// Spec A (cobrança), D19: a faixa de cobrança de qualquer usuário; só o responsável recebe o resto (conferido no código)
				"GET /api/conta/cobranca",
				// Spec AS (DAS.3): o responsável gera o link do cartão no Asaas (conferido no código)
				"POST /api/conta/cobranca/cartao",
				// Spec D (dados cadastrais): qualquer usuário lê (o responsável recebe a ficha toda) e busca o CEP; o PUT confere o responsável e o "ver como" no código
				"GET /api/conta/dados-cadastrais", "PUT /api/conta/dados-cadastrais", "GET /api/conta/cep/{cep}",
				"GET /api/equipe/acesso-atual", "DELETE /api/equipe/acesso-atual", "POST /api/equipe/acesso-atual/editar");
		SO_MASTER = conjunto(
				"DELETE /api/usuarios/{id}", "GET /api/auditoria", "GET /api/usuarios", "GET /api/usuarios/{id}",
				"POST /api/auth/passe", "POST /api/usuarios", "POST /api/usuarios/{id}/senha", "PUT /api/usuarios/{id}");
		SO_EQUIPE = conjunto(
				"DELETE /api/equipe/acessos/{id}", "GET /api/equipe/clientes", "POST /api/equipe/clientes", "POST /api/equipe/clientes/{id}/aceites",
				"POST /api/equipe/clientes/{id}/acesso", "GET /api/equipe/suporte/clientes", "GET /api/equipe/suporte/clientes/{id}",
				"POST /api/equipe/suporte/clientes/{id}/atendimentos", "PUT /api/equipe/clientes/{id}/ativacao/etapas/{etapa}",
				"PUT /api/equipe/clientes/{id}/conta-de-teste", "GET /api/equipe/cadastros",
				"GET /api/equipe/cadastros/aprovados",
				"GET /api/equipe/atualizacoes",
				// Spec O, O4: a fila única de conversas esperando a equipe, de todos os clientes
				"GET /api/equipe/esperando",
				// Spec U5, U14: a contagem de contas com a base em bloco único (a Visão geral da equipe)
				"GET /api/equipe/suporte/bases-em-bloco-unico",
				"GET /api/equipe/cadastros/{id}",
				"POST /api/equipe/cadastros/{id}/aprovar",
				"POST /api/equipe/cadastros/{id}/recusar",
				// Spec D (dados cadastrais): a ficha vigente com o histórico, a gravação, a repetição no Asaas e a busca de CEP
				"GET /api/equipe/clientes/{id}/dados-cadastrais", "PUT /api/equipe/clientes/{id}/dados-cadastrais",
				"POST /api/equipe/clientes/{id}/dados-cadastrais/asaas",
				"GET /api/equipe/cep/{cep}",
				// Spec A (cobrança): planos e preços, a assinatura de um cliente, as condições, a baixa manual, a régua e o Asaas
				"GET /api/equipe/planos", "POST /api/equipe/planos", "PATCH /api/equipe/planos/{codigo}", "POST /api/equipe/planos/{codigo}/precos",
				"GET /api/equipe/planos/{codigo}/assinaturas", "GET /api/equipe/clientes/{id}/cobranca", "POST /api/equipe/clientes/{id}/assinatura",
				"POST /api/equipe/clientes/{id}/assinatura/condicoes", "POST /api/equipe/clientes/{id}/assinatura/condicoes/{cid}/encerrar",
				"POST /api/equipe/clientes/{id}/pagamentos/manual", "POST /api/equipe/clientes/{id}/assinatura/suspender",
				"POST /api/equipe/clientes/{id}/assinatura/reativar", "POST /api/equipe/clientes/{id}/assinatura/cancelar", "GET /api/equipe/cobranca/previa",
				"POST /api/equipe/clientes/{id}/assinatura/asaas", "POST /api/equipe/clientes/{id}/assinatura/asaas/sincronizar",
				// Spec AS: o link do cartão (checkout recorrente) e a troca de periodicidade em teste
				"POST /api/equipe/clientes/{id}/assinatura/asaas/cartao", "PATCH /api/equipe/clientes/{id}/assinatura",
				// Spec O5: Acessos do cliente (as funções extras liberadas por cliente, com motivo)
				"GET /api/equipe/clientes/{id}/acessos", "PUT /api/equipe/clientes/{id}/acessos/{funcao}",
				// Spec O6: Administração > Logs e Auditoria "por cliente" (a leitura de um cliente pela equipe, com o cliente no caminho)
				"GET /api/equipe/clientes/{id}/logs", "GET /api/equipe/clientes/{id}/auditoria",
				// Spec T2: a paleta do painel da equipe (uma só para a instalação)
				"GET /api/equipe/tema", "PUT /api/equipe/tema",
				// Spec I2: Configurações › IA (regras fixas, modelos de segmento e ajustes padrão); gravar e publicar só o administrador, conferido no código
				"GET /api/equipe/ia/regras-fixas",
				"PUT /api/equipe/ia/regras-fixas/rascunho",
				"DELETE /api/equipe/ia/regras-fixas/rascunho",
				"POST /api/equipe/ia/regras-fixas/previa",
				"POST /api/equipe/ia/regras-fixas/publicar",
				"GET /api/equipe/ia/regras-fixas/versoes",
				"GET /api/equipe/ia/regras-fixas/versoes/{versao}",
				"POST /api/equipe/ia/regras-fixas/versoes/{versao}/voltar",
				// Spec AG4 (DG4.9): a camada "regras da agenda", no molde das regras fixas
				"GET /api/equipe/ia/regras-da-agenda",
				"PUT /api/equipe/ia/regras-da-agenda/rascunho",
				"DELETE /api/equipe/ia/regras-da-agenda/rascunho",
				"POST /api/equipe/ia/regras-da-agenda/previa",
				"POST /api/equipe/ia/regras-da-agenda/publicar",
				"GET /api/equipe/ia/regras-da-agenda/versoes",
				"GET /api/equipe/ia/regras-da-agenda/versoes/{versao}",
				"POST /api/equipe/ia/regras-da-agenda/versoes/{versao}/voltar",
				"GET /api/equipe/ia/segmentos",
				"GET /api/equipe/ia/segmentos/{segmento}",
				"PUT /api/equipe/ia/segmentos/{segmento}/rascunho",
				"DELETE /api/equipe/ia/segmentos/{segmento}/rascunho",
				"POST /api/equipe/ia/segmentos/{segmento}/previa",
				"POST /api/equipe/ia/segmentos/{segmento}/publicar",
				"GET /api/equipe/ia/segmentos/{segmento}/versoes",
				"GET /api/equipe/ia/segmentos/{segmento}/versoes/{versao}",
				"POST /api/equipe/ia/segmentos/{segmento}/versoes/{versao}/voltar",
				"GET /api/equipe/ia/ajustes-padrao",
				"PUT /api/equipe/ia/ajustes-padrao",
				// Spec I2, CAI2.5: quem da equipe pode publicar a IA (só o dono liga e desliga, conferido no código)
				"GET /api/equipe/membros", "PUT /api/equipe/membros/{id}/publicar-ia",
				// Spec U5, U24: a tela Pessoas (só o dono, conferido no código)
				"GET /api/equipe/membros/todos", "POST /api/equipe/membros", "PUT /api/equipe/membros/{id}/ativo", "POST /api/equipe/membros/{id}/senha",
				// Spec LD (LD3): a tela Leads do site (apagar é só do dono, conferido no código)
				"GET /api/equipe/leads", "POST /api/equipe/leads", "PATCH /api/equipe/leads/{id}", "POST /api/equipe/leads/{id}/abrir-conversa",
				"DELETE /api/equipe/leads/{id}");
		SO_EQUIPE_FORA_DA_INSTALACAO = conjunto(
				"DELETE /api/numeros/{id}", "PATCH /api/numeros/{id}", "POST /api/numeros/{id}/desconectar", "POST /api/numeros/{id}/sincronizar-webhook");
		SO_MASTER_NO_ATENDIMENTO = conjunto(
				"POST /api/conversas", "PUT /api/conversas/{id}/destino");
		// O painel do cliente lê o modo antes da troca da senha provisória: a troca abre dentro do shell do cliente (spec P, CAP.10)
		DURANTE_TROCA_DE_SENHA = conjunto(
				"GET /api/eu", "POST /api/auth/senha", "GET /api/cliente/painel");
		SEM_SESSAO = conjunto(
				"GET /", "GET /admin", "GET /admin/{caminho:path}", "GET /api/conta/termos", "GET /api/conta/termos/{documento}/{versao}",
				"POST /api/auth/login", "POST /api/auth/passe/trocar", "GET /api/conta/config", "POST /api/conta/cadastro", "POST /api/conta/verificar",
				"POST /api/conta/verificar/reenviar", "POST /api/conta/senha/esqueci", "POST /api/conta/senha/redefinir", "POST /api/conta/convite/aceitar",
				"GET /api/conta/google/inicio", "GET /api/conta/google/retorno", "POST /api/conta/google/trocar",
				"POST /gateway/retorno", "POST /gateway/retorno/", "POST /webhook", "POST /webhook/evolution/{instancia}/{token}",
				// Spec A (cobrança), A3: o webhook do Asaas, autenticado pelo token do próprio webhook (cabeçalho asaas-access-token), nunca por sessão
				"POST /api/asaas/webhook",
				// Spec LD (LD2): o formulário da página de venda grava o lead; sem sessão, com isca, limites de taxa e chave própria
				"POST /api/site/lead");
		FUNCOES.values().forEach(f -> {
			f.ver().forEach(rota -> incluir(rota, f.nome(), VER));
			f.editar().forEach(rota -> incluir(rota, f.nome(), EDITAR));
		});
		LIVRES.forEach(rota -> incluir(rota, LIVRE, null));
		SO_MASTER.forEach(rota -> incluir(rota, MASTER, null));
		SO_EQUIPE.forEach(rota -> incluir(rota, EQUIPE, null));
	}

	private CatalogoDePermissoes() {
	}

	private static void adicionar(Map<String, Funcao> funcoes, String nome, String rotulo, List<String> perfis, String modulo,
			Map<String, String> rotuloPorPerfil, List<Rota> ver, List<Rota> editar) {
		funcoes.put(nome, new Funcao(nome, rotulo, perfis, ver, editar, modulo, rotuloPorPerfil));
	}

	private static List<Rota> rotas(String... pares) {
		return java.util.Arrays.stream(pares).map(CatalogoDePermissoes::rota).toList();
	}

	private static Set<Rota> conjunto(String... pares) {
		return Set.copyOf(rotas(pares));
	}

	private static Rota rota(String par) {
		int espaco = par.indexOf(' ');
		return new Rota(par.substring(0, espaco), par.substring(espaco + 1));
	}

	private static void incluir(Rota rota, String funcao, @org.jspecify.annotations.Nullable String nivel) {
		if (INDICE.put(rota, new String[]{funcao, nivel}) != null) {
			throw new IllegalStateException(rota + " aparece duas vezes no catálogo de permissões");
		}
	}

	/** {função, nível} da rota (ou {LIVRE, null} / {MASTER, null}); null se ela não está no catálogo. */
	public static String[] exigencia(String metodo, String caminho) {
		return INDICE.get(new Rota(metodo, caminho));
	}

	public static List<String> funcoesDoPerfil(String perfil) {
		return FUNCOES.values().stream().filter(f -> f.perfis().contains(perfil)).map(Funcao::nome).toList();
	}

	/** O nível mais alto que a função tem. */
	public static String nivelMaximo(String funcao) {
		return FUNCOES.get(funcao).niveis().getLast();
	}

	/** As funções do perfil para a grade do painel, na ordem do catálogo. */
	public static List<Map<String, Object>> catalogoDoPerfil(String perfil) {
		return funcoesDoPerfil(perfil).stream().map(nome -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("funcao", nome);
			item.put("rotulo", FUNCOES.get(nome).rotuloNo(perfil));
			item.put("niveis", FUNCOES.get(nome).niveis());
			return (Map<String, Object>) item;
		}).collect(Collectors.toList());
	}
}
