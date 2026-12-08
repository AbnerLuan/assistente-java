package br.com.confirmia.assistente.cliente;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.ia.RespostaDaIaPorNumero;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.limites.PortaoDoNumeroNovo;
import br.com.confirmia.assistente.base.equipe.FuncoesExtras;
import br.com.confirmia.assistente.base.equipe.FuncoesLiberadas;
import br.com.confirmia.assistente.base.equipe.provisionamento.EtapasDaAtivacao;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * O que o painel do cliente precisa saber ao abrir (spec P, D3, D10, D14 e D18): o modo, decidido aqui no servidor e só obedecido pelo front. {@code cliente} (a tela do cliente)
 * só para quem não é a instalação e com a chave ligada; o cliente da instalação (a operação de hoje), o membro da equipe sem acesso, e tudo com a chave desligada, ficam em
 * {@code operacao}. A sessão de acesso da equipe a um cliente vê o painel dele ({@code ver_como}).
 */
@Component
@NoPerfilAtendimento
@EnableConfigurationProperties(PainelDoClienteProperties.class)
public class PainelDoCliente {

	public static final String MODO_CLIENTE = "cliente";
	public static final String MODO_OPERACAO = "operacao";
	private static final String MENSAGEM_DO_SUPORTE = "Olá! Preciso de ajuda com o Deu Retorno.";

	/** O cliente na tela: o nome, o nome de exibição e se há logo (P3, D15). */
	@JsonPropertyOrder({"nome", "nome_exibicao", "tem_logo"})
	public record DadosDoCliente(String nome, @JsonProperty("nome_exibicao") @Nullable String nomeExibicao, @JsonProperty("tem_logo") boolean temLogo) {
	}

	/** Em sessão de acesso da equipe: se ela só vê ou também edita. */
	public record VerComo(String modo) {
	}

	/** Um passo da lista de primeiros passos, conferido nos fatos (D14); {@code feito} nulo só seria o que o servidor não consegue conferir (a tela o mostra como link). */
	public record Passo(String passo, @Nullable Boolean feito) {
	}

	/** Spec U5 lote 2 (U4): a IA responde neste número agora? O motivo e a frase vêm da {@code RespostaDaIa}, a regra única. */
	@JsonPropertyOrder({"numero_id", "apelido", "principal", "conexao", "com_servicos", "responde", "motivo", "frase"})
	public record IaDoNumero(@JsonProperty("numero_id") long numeroId, @Nullable String apelido, boolean principal, String conexao,
			@JsonProperty("com_servicos") boolean comServicos, boolean responde,
			String motivo, String frase) {
	}

	/** O "fale com a gente": o link do WhatsApp da empresa (config). O sistema só mostra, nunca envia. */
	public record Suporte(String whatsapp, String link) {
	}

	/** {@code numeros_limite} (spec O, O7): quantos números de WhatsApp o cliente pode ter; só no modo {@code cliente} (na operação a chave nem aparece). */
	@JsonPropertyOrder({"modo", "cliente", "responsavel", "ver_como", "menu", "primeiros_passos", "suporte", "numeros_limite", "ia_por_numero", "ativacao"})
	public record Painel(String modo, @Nullable DadosDoCliente cliente, boolean responsavel, @JsonProperty("ver_como") @Nullable VerComo verComo,
			List<String> menu, @JsonProperty("primeiros_passos") @Nullable List<Passo> primeirosPassos,
			@JsonInclude(JsonInclude.Include.NON_NULL) @Nullable List<EtapasDaAtivacao.Etapa> ativacao, @Nullable Suporte suporte,
			@JsonProperty("numeros_limite") @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Integer numerosLimite,
			@JsonProperty("ia_por_numero") @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable List<IaDoNumero> iaPorNumero) {
	}

	private final PainelDoClienteProperties propriedades;
	private final Permissoes permissoes;
	private final RepositorioDoPainel repositorio;
	/** A chave dos relatórios (spec R): sem ela o item "Relatórios" não aparece no menu. */
	private final boolean relatorios;
	private final RegistroDeAceites aceites;
	private final FuncoesLiberadas liberadas;
	private final EtapasDaAtivacao ativacao;
	private final RespostaDaIaPorNumero leitor;
	private final org.springframework.beans.factory.ObjectProvider<br.com.confirmia.assistente.base.cliente.ItemDoMenuDoCliente> itensDoMenu;

	PainelDoCliente(PainelDoClienteProperties propriedades, Permissoes permissoes, RepositorioDoPainel repositorio, RegistroDeAceites aceites,
			FuncoesLiberadas liberadas, RespostaDaIaPorNumero leitor, EtapasDaAtivacao ativacao,
			org.springframework.beans.factory.ObjectProvider<br.com.confirmia.assistente.base.cliente.ItemDoMenuDoCliente> itensDoMenu,
			@Value("${assistente.relatorios.ativo:false}") boolean relatorios) {
		this.itensDoMenu = itensDoMenu;
		this.liberadas = liberadas;
		this.ativacao = ativacao;
		this.leitor = leitor;
		this.propriedades = propriedades;
		this.permissoes = permissoes;
		this.repositorio = repositorio;
		this.aceites = aceites;
		this.relatorios = relatorios;
	}

	/** A chave está ligada? Com ela desligada, as rotas {@code /api/cliente/*} (menos o painel) respondem 404. */
	public boolean ativo() {
		return propriedades.ativo();
	}

	/** O pedido é do painel do cliente (chave ligada e cliente que não é o da instalação)? */
	public boolean modoCliente() {
		return propriedades.ativo() && !permissoes.daInstalacao();
	}

	/** A identidade do cliente do contexto, para telas e relatórios que levam o nome dele no topo (o nome de exibição e o logo vêm na P3). */
	public DadosDoCliente identidade() {
		return new DadosDoCliente(repositorio.nomeDoCliente(), null, false);
	}

	public Painel painel(Sessao sessao) {
		if (!modoCliente()) {
			return new Painel(MODO_OPERACAO, null, false, null, List.of(), null, null, null, null, null);
		}
		Map<String, String> funcoes = sessao.dono() ? permissoes.doMaster() : permissoes.efetivas(sessao.usuarioId());
		var equipe = sessao.equipe();
		VerComo verComo = equipe != null && equipe.comAcesso() ? new VerComo(equipe.modo().valor()) : null;
		var identidade = repositorio.identidade();
		var ia = leitor.doClienteAtual();
		return new Painel(MODO_CLIENTE, new DadosDoCliente(repositorio.nomeDoCliente(), identidade.nomeExibicao(), identidade.temLogo()), responsavel(sessao),
				verComo, menu(funcoes),
				primeirosPassos(ia), ativacaoEmAndamento(), suporte(), liberadas.limite(FuncoesExtras.NUMEROS_DE_WHATSAPP),
				ia.stream()
						.map(n -> new IaDoNumero(n.numeroId(), n.apelido(), n.principal(), n.conexao(), n.comServicos(), n.responde(), n.motivo(), n.frase()))
						.toList());
	}

	/** Sem a conta (C1) ainda não há o "responsável": quem pode apagar dados de contato (D17.5) faz o papel dele; na sessão de acesso da equipe no modo "ver" nunca é. */
	public boolean responsavel(Sessao sessao) {
		Map<String, String> funcoes = sessao.dono() ? permissoes.doMaster() : permissoes.efetivas(sessao.usuarioId());
		var equipe = sessao.equipe();
		boolean soVe = equipe != null && equipe.comAcesso() && "ver".equals(equipe.modo().valor());
		return !soVe && Permissoes.ehResponsavel(funcoes);
	}

	/** O que existe para esta pessoa, pelas funções que ela tem (o front monta o menu só com isto). Retomadas e Agenda entram quando o bloco "atendimento que vende" as criar. */
	private List<String> menu(Map<String, String> funcoes) {
		var menu = new ArrayList<String>();
		if (funcoes.containsKey("atendimento_indicadores")) {
			menu.add("inicio");
			// Spec P1 (P1.3): os indicadores têm item no menu, logo abaixo de Início, pela mesma função que a rota exige
			menu.add("indicadores");
		}
		if (funcoes.containsKey("atendimento_conversas")) {
			menu.add("conversas");
		}
		if (funcoes.containsKey("atendimento_fila")) {
			menu.add("esperando");
		}
		// P2 (D4): Configurar a IA e Meu WhatsApp, pelas funções cliente_config e numeros
		if (funcoes.containsKey("cliente_config")) {
			menu.add("configurar");
		}
		if (funcoes.containsKey("numeros")) {
			menu.add("whatsapp");
		}
		// AG2 (DAG2.17): itens que outros módulos acrescentam (a configuração da agenda, com o portão aberto); sem eles o menu é o de sempre
		itensDoMenu.orderedStream().forEach(item -> item.item(funcoes).ifPresent(menu::add));
		if (relatorios && funcoes.containsKey("cliente_relatorio")) {
			menu.add("relatorios");
		}
		// O5 (D5): Envio em massa só aparece se a equipe liberou a função para este cliente (a função técnica sozinha não basta: na "ver como" do administrador ela vem sempre)
		if (funcoes.containsKey("atendimento_envio_massa") && liberadas.ligada(FuncoesExtras.ENVIO_EM_MASSA)) {
			menu.add("envio-em-massa");
		}
		// P4 (D16): a equipe da clínica, só para quem tem cliente_equipe (o responsável)
		if (funcoes.containsKey("cliente_equipe")) {
			menu.add("equipe");
		}
		menu.add("conta");
		return menu;
	}

	/** Os primeiros passos (D14), conferidos nos fatos; {@code null} quando estão todos feitos ou o responsável os dispensou (o cartão some do Início). */
	private @Nullable List<Passo> primeirosPassos(List<RespostaDaIaPorNumero.DoNumero> ia) {
		if (repositorio.primeirosPassosDispensados()) {
			return null;
		}
		// U5 lote 2: "conectar" e "a IA responde" olham o número principal; outro número caído é aviso fora do checklist
		// (sem nenhum marcado como principal, vale o primeiro)
		var principal = ia.stream().filter(RespostaDaIaPorNumero.DoNumero::principal).findFirst().orElse(ia.isEmpty() ? null : ia.getFirst());
		var passos = List.of(new Passo("termo", aceites.emDia(PortaoDoNumeroNovo.TERMO_DE_RISCO)),
				new Passo("conectar", principal != null && "conectado".equals(principal.conexao())),
				new Passo("base", principal != null && principal.comServicos()), new Passo("instrucoes", repositorio.instrucoesRevisadas()),
				new Passo("ia", principal != null && principal.fatosDuradouros()), new Passo("teste", repositorio.temEnvioDaIa()));
		boolean todosFeitos = passos.stream().allMatch(p -> p.feito() == null || p.feito());
		return todosFeitos ? null : passos;
	}

	/** As seis etapas da ativação feita pela equipe (spec X, lote 2); {@code null} (a chave some) quando a IA já responde e o Início volta ao normal. */
	private @Nullable List<EtapasDaAtivacao.Etapa> ativacaoEmAndamento() {
		var etapas = ativacao.doClienteAtual();
		return EtapasDaAtivacao.concluida(etapas) ? null : etapas;
	}

	private @Nullable Suporte suporte() {
		String numero = propriedades.suporteWhatsapp();
		if (numero.isEmpty()) {
			return null;
		}
		return new Suporte(numero, "https://wa.me/" + numero + "?text=" + URLEncoder.encode(MENSAGEM_DO_SUPORTE, StandardCharsets.UTF_8));
	}

	/**
	 * Na primeira vez que a pessoa do cliente salva Configurar a IA, o passo "revisar as instruções" fica feito (D14). A equipe em sessão de acesso editando não conta: o passo é do cliente.
	 */
	public void instrucoesRevisadas(Sessao sessao) {
		if (sessao.equipe() == null) {
			repositorio.marcarInstrucoesRevisadas();
		}
	}

	/** {@code POST /api/cliente/primeiros-passos}: "revisei" (quem configura a IA) ou "dispensar" (só o responsável: {@code 403 "responsavel"}). */
	public void primeirosPassos(Sessao sessao, String acao) {
		switch (acao) {
			case "revisei" -> instrucoesRevisadas(sessao);
			case "dispensar" -> {
				if (!responsavel(sessao)) {
					throw new ErroHttp(403, "responsavel");
				}
				repositorio.dispensarPrimeirosPassos();
			}
			default -> throw new IllegalArgumentException("ação desconhecida: " + acao);
		}
	}
}
