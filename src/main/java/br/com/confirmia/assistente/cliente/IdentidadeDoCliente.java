package br.com.confirmia.assistente.cliente;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.Sessao;

/**
 * O nome de exibição e o logo do cliente (spec P, D15). Só o responsável troca (403 "responsavel"); qualquer usuário do cliente lê. O logo é conferido pelos bytes (PNG, JPEG ou
 * WebP; nunca SVG), tem teto de 256 KiB e de 1024 por 1024, e é guardado no banco do cliente (RLS): a leitura nunca alcança o de outro cliente.
 */
@Component
@NoPerfilAtendimento
class IdentidadeDoCliente {

	static final int LOGO_MAXIMO_BYTES = 256 * 1024;
	static final int NOME_MAXIMO = 60;
	/** O maior texto base64 que cabe em {@link #LOGO_MAXIMO_BYTES} bytes: recusado antes de decodificar. */
	private static final int BASE64_MAXIMO = (LOGO_MAXIMO_BYTES + 2) / 3 * 4;

	/** As três paletas prontas do painel (spec T, D2). Não existe paleta livre: o banco tem o mesmo CHECK. */
	static final java.util.List<String> TEMAS = java.util.List.of("deu-retorno", "deu-retorno-escuro", "otimiza");

	@JsonPropertyOrder({"nome", "nome_exibicao", "tem_logo", "tema"})
	record Identidade(String nome, @JsonProperty("nome_exibicao") @Nullable String nomeExibicao, @JsonProperty("tem_logo") boolean temLogo, String tema) {
	}

	/** O que o PUT pede: o nome (nulo = volta ao nome do cliente) e o que fazer com o logo. */
	static final class Pedido {

		private final @Nullable String nome;

		private final boolean trocarLogo;

		private final byte @Nullable [] logo;

		private final boolean trocarNome;

		private final @Nullable String tema;

		/** {@code trocarNome} falso só vale com {@code tema} (o corpo que muda só a paleta); {@code tema} nulo mantém o tema gravado. */
		Pedido(@Nullable String nome, boolean trocarNome, boolean trocarLogo, byte @Nullable [] logo, @Nullable String tema) {
			this.nome = nome;
			this.trocarNome = trocarNome;
			this.trocarLogo = trocarLogo;
			this.logo = logo;
			this.tema = tema;
		}

		boolean trocarNome() {
			return trocarNome;
		}

		@Nullable
		String tema() {
			return tema;
		}

		@Nullable
		String nome() {
			return nome;
		}

		boolean trocarLogo() {
			return trocarLogo;
		}

		byte @Nullable [] logo() {
			return logo;
		}

	}

	private final RepositorioDoPainel repositorio;
	private final PainelDoCliente painel;

	IdentidadeDoCliente(RepositorioDoPainel repositorio, PainelDoCliente painel) {
		this.repositorio = repositorio;
		this.painel = painel;
	}

	Identidade identidade() {
		var i = repositorio.identidade();
		return new Identidade(repositorio.nomeDoCliente(), i.nomeExibicao(), i.temLogo(), i.tema());
	}

	Optional<RepositorioDoPainel.Logo> logo() {
		return repositorio.logo();
	}

	/** Só o responsável (D15); a equipe em sessão de acesso no modo editar vale como ele, no modo ver já foi barrada na escrita ({@code 403 "somente_leitura"}). */
	void exigirResponsavel(Sessao sessao) {
		if (!painel.responsavel(sessao)) {
			throw new ErroHttp(403, "responsavel");
		}
	}

	/**
	 * O nome de exibição: aparado, de 1 a 60 caracteres, sem NUL, controles, separadores de linha nem marcas de direção do texto (que trocam a ordem do que se lê). Vazio ou nulo
	 * volta ao nome do cliente.
	 */
	static @Nullable String nomeValido(Erros erros, java.util.List<Object> loc, String bruto) {
		String nome = br.com.confirmia.assistente.base.erro.Pydantic.strip(bruto);
		if (nome.isEmpty()) {
			return null;
		}
		if (nome.codePointCount(0, nome.length()) > NOME_MAXIMO) {
			erros.adicionar(loc, "String should have at most " + NOME_MAXIMO + " characters");
			return null;
		}
		if (nome.codePoints().anyMatch(IdentidadeDoCliente::proibido)) {
			erros.adicionar(loc, "String should not contain control characters");
			return null;
		}
		return nome;
	}

	static boolean proibido(int c) {
		int tipo = Character.getType(c);
		return tipo == Character.CONTROL || tipo == Character.FORMAT || tipo == Character.LINE_SEPARATOR || tipo == Character.PARAGRAPH_SEPARATOR
				|| tipo == Character.SURROGATE
				|| tipo == Character.UNASSIGNED || (c >= 0x202A && c <= 0x202E) || (c >= 0x2066 && c <= 0x2069) || c == 0x061C || c == 0x200E || c == 0x200F;
	}

	/** Decodifica e confere o logo: 413 acima do teto, 415 fora de PNG/JPEG/WebP, 422 base64 ruim ou dimensões fora de 1 a 1024. */
	static byte[] logoValido(Erros erros, java.util.List<Object> loc, String base64) {
		if (base64.length() > BASE64_MAXIMO) {
			throw new ErroHttp(413, "logo_grande_demais");
		}
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(base64);
		}
		catch (IllegalArgumentException falha) {
			erros.adicionar(loc, "Input should be a valid base64 string");
			return new byte[0];
		}
		if (bytes.length == 0) {
			erros.adicionar(loc, "Input should be a non-empty image");
			return bytes;
		}
		if (bytes.length > LOGO_MAXIMO_BYTES) {
			throw new ErroHttp(413, "logo_grande_demais");
		}
		var lida = ImagemDoLogo.ler(bytes).orElseThrow(() -> new ErroHttp(415, "formato_nao_suportado"));
		if (!ImagemDoLogo.dentroDoLimite(lida)) {
			erros.adicionar(loc, "Image dimensions should be between 1x1 and " + ImagemDoLogo.LADO_MAXIMO + "x" + ImagemDoLogo.LADO_MAXIMO + " pixels");
		}
		return bytes;
	}

	Identidade gravar(Pedido pedido) {
		if (!pedido.trocarNome() && !pedido.trocarLogo()) {
			repositorio.gravarTema(Objects.requireNonNull(pedido.tema()));
		}
		else if (!pedido.trocarLogo()) {
			repositorio.gravarNomeDeExibicao(pedido.nome(), pedido.tema());
		}
		else if (pedido.logo() == null) {
			repositorio.gravarIdentidade(pedido.nome(), null, pedido.tema());
		}
		else {
			byte[] bytes = pedido.logo();
			String tipo = ImagemDoLogo.tipo(bytes).orElseThrow(() -> new ErroHttp(415, "formato_nao_suportado"));
			repositorio.gravarIdentidade(pedido.nome(), new RepositorioDoPainel.Logo(bytes, tipo, sha256(bytes)), pedido.tema());
		}
		return identidade();
	}

	static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (NoSuchAlgorithmException falha) {
			throw new IllegalStateException(falha);
		}
	}

	static String etag(String sha256) {
		return "\"" + sha256 + "\"";
	}

	static boolean etagCasa(@Nullable String cabecalho, String sha256) {
		if (cabecalho == null) {
			return false;
		}
		String meu = etag(sha256);
		for (String candidato : cabecalho.split(",", -1)) {
			String c = candidato.strip();
			if (c.equals("*") || c.equals(meu) || c.equals("W/" + meu)) {
				return true;
			}
		}
		return false;
	}
}
