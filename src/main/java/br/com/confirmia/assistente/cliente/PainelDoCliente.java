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
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;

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

	/** O cliente na tela: o nome (de exibição e logo vêm na P3). */
	@JsonPropertyOrder({"nome", "nome_exibicao", "tem_logo"})
	public record DadosDoCliente(String nome, @JsonProperty("nome_exibicao") @Nullable String nomeExibicao, @JsonProperty("tem_logo") boolean temLogo) {
	}

	/** Em sessão de acesso da equipe: se ela só vê ou também edita. */
	public record VerComo(String modo) {
	}

	/** Um passo da lista de primeiros passos; {@code feito} nulo é o que o servidor ainda não consegue conferir (o termo, até a conta C1): a tela mostra como link. */
	public record Passo(String passo, @Nullable Boolean feito) {
	}

	/** O "fale com a gente": o link do WhatsApp da empresa (config). O sistema só mostra, nunca envia. */
	public record Suporte(String whatsapp, String link) {
	}

	@JsonPropertyOrder({"modo", "cliente", "responsavel", "ver_como", "menu", "primeiros_passos", "suporte"})
	public record Painel(String modo, @Nullable DadosDoCliente cliente, boolean responsavel, @JsonProperty("ver_como") @Nullable VerComo verComo,
			List<String> menu, @JsonProperty("primeiros_passos") @Nullable List<Passo> primeirosPassos, @Nullable Suporte suporte) {
	}

	private final PainelDoClienteProperties propriedades;
	private final Permissoes permissoes;
	private final RepositorioDoPainel repositorio;
	/** A chave dos relatórios (spec R): sem ela o item "Relatórios" não aparece no menu. */
	private final boolean relatorios;

	PainelDoCliente(PainelDoClienteProperties propriedades, Permissoes permissoes, RepositorioDoPainel repositorio,
			@Value("${assistente.relatorios.ativo:false}") boolean relatorios) {
		this.propriedades = propriedades;
		this.permissoes = permissoes;
		this.repositorio = repositorio;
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
			return new Painel(MODO_OPERACAO, null, false, null, List.of(), null, null);
		}
		Map<String, String> funcoes = sessao.dono() ? permissoes.doMaster() : permissoes.efetivas(sessao.usuarioId());
		var equipe = sessao.equipe();
		VerComo verComo = equipe != null && equipe.comAcesso() ? new VerComo(equipe.modo().valor()) : null;
		// Sem a conta (C1) ainda não há o "responsável": quem pode apagar dados de contato (D17.5) faz o papel dele
		// Na sessão de acesso da equipe no modo "ver" não há ação de escrita: nunca é o responsável
		boolean responsavel = !(verComo != null && "ver".equals(verComo.modo())) && "editar".equals(funcoes.get("atendimento_exclusao"));
		return new Painel(MODO_CLIENTE, new DadosDoCliente(repositorio.nomeDoCliente(), null, false), responsavel, verComo, menu(funcoes),
				primeirosPassos(), suporte());
	}

	/** O que existe para esta pessoa, pelas funções que ela tem (o front monta o menu só com isto). Retomadas e Agenda entram quando o bloco "atendimento que vende" as criar. */
	private List<String> menu(Map<String, String> funcoes) {
		var menu = new ArrayList<String>();
		if (funcoes.containsKey("atendimento_indicadores")) {
			menu.add("inicio");
		}
		if (funcoes.containsKey("atendimento_conversas")) {
			menu.add("conversas");
		}
		if (funcoes.containsKey("atendimento_fila")) {
			menu.add("esperando");
		}
		if (relatorios && funcoes.containsKey("cliente_relatorio")) {
			menu.add("relatorios");
		}
		menu.add("conta");
		return menu;
	}

	/** Os primeiros passos (D14), conferidos nos fatos; {@code null} quando os conferíveis estão todos feitos (o cartão some do Início). */
	private @Nullable List<Passo> primeirosPassos() {
		var passos = List.of(new Passo("termo", null), new Passo("conectar", repositorio.temNumeroConectado()),
				new Passo("instrucoes", repositorio.temInstrucoes()), new Passo("teste", repositorio.temEnvioDaIa()));
		boolean todosFeitos = passos.stream().allMatch(p -> p.feito() == null || p.feito());
		return todosFeitos ? null : passos;
	}

	private @Nullable Suporte suporte() {
		String numero = propriedades.suporteWhatsapp();
		if (numero.isEmpty()) {
			return null;
		}
		return new Suporte(numero, "https://wa.me/" + numero + "?text=" + URLEncoder.encode(MENSAGEM_DO_SUPORTE, StandardCharsets.UTF_8));
	}
}
