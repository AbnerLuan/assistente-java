package br.com.confirmia.assistente.base.termos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os termos vigentes (spec C, C1, D8). O manifesto ({@code termos/manifesto.json}) lista, por documento, o {@code codigo}, o {@code titulo}, a {@code versao}
 * vigente, {@code exige_novo_aceite} e, se quiser, o {@code arquivo} (o padrão é {@code <codigo>/<versao>.md}, ao lado do manifesto). O SHA-256 de cada arquivo (sobre os bytes) é
 * calculado na subida e, se o manifesto declara {@code sha256}, tem de conferir (senão a subida cai), e um manifesto que cita arquivo que não existe derruba a subida com a mensagem do que falta (CAC.4). As versões antigas continuam
 * legíveis pelo mesmo caminho {@code <codigo>/<versao>.md}: o histórico do git é a prova do texto de cada versão. O texto jurídico não é desta spec.
 */
@Component
public class DocumentosVigentes {

	private static final Pattern CODIGO = Pattern.compile("[a-z0-9][a-z0-9-]{0,59}");
	private static final Pattern VERSAO = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.-]{0,29}");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private record Lido(DocumentoDeTermo documento, String arquivo) {
	}

	private final Resource manifesto;
	private final List<Lido> lidos;
	private final List<DocumentoDeTermo> vigentes;

	DocumentosVigentes(@Value("${assistente.conta.termos.manifesto:classpath:termos/manifesto.json}") Resource manifesto) {
		this.manifesto = manifesto;
		this.lidos = List.copyOf(ler(manifesto));
		this.vigentes = lidos.stream().map(Lido::documento).toList();
	}

	public List<DocumentoDeTermo> vigentes() {
		return vigentes;
	}

	public Optional<DocumentoDeTermo> vigente(String codigo) {
		return vigentes.stream().filter(d -> d.codigo().equals(codigo)).findFirst();
	}

	/** Existe o documento com esta versão (vigente ou antiga, desde que o arquivo esteja no repositório)? */
	public boolean existe(String codigo, String versao) {
		return texto(codigo, versao).isPresent();
	}

	/** O texto (markdown) de uma versão, ou vazio se o código ou a versão não existem. Código e versão fora do padrão nunca chegam ao sistema de arquivos. */
	public Optional<String> texto(String codigo, String versao) {
		return bytes(codigo, versao).map(b -> new String(b, StandardCharsets.UTF_8));
	}

	/** Os bytes do arquivo de uma versão: é sobre eles que o SHA-256 vale (não sobre o texto decodificado). */
	private Optional<byte[]> bytes(String codigo, String versao) {
		// Só código que está no manifesto (as versões antigas dele seguem legíveis): nada fora dele chega ao sistema de arquivos
		if (!CODIGO.matcher(codigo).matches() || !VERSAO.matcher(versao).matches() || lidos.stream().noneMatch(l -> l.documento().codigo().equals(codigo))) {
			return Optional.empty();
		}
		String caminho = lidos.stream().filter(l -> l.documento().codigo().equals(codigo) && l.documento().versao().equals(versao)).map(Lido::arquivo)
				.findFirst().orElse(codigo + "/" + versao + ".md");
		try {
			Resource arquivo = manifesto.createRelative(caminho);
			if (!arquivo.exists()) {
				return Optional.empty();
			}
			return Optional.of(arquivo.getInputStream().readAllBytes());
		}
		catch (IOException erro) {
			return Optional.empty();
		}
	}

	/** O SHA-256 (hex) dos bytes do arquivo de uma versão que existe. */
	public Optional<String> sha256(String codigo, String versao) {
		return bytes(codigo, versao).map(DocumentosVigentes::hash);
	}

	private static String arquivoDe(JsonNode item, String codigo, String versao) {
		JsonNode declarado = item.get("arquivo");
		return declarado != null && declarado.isString() ? declarado.asString() : codigo + "/" + versao + ".md";
	}

	private static List<Lido> ler(Resource manifesto) {
		JsonNode raiz;
		try {
			raiz = JSON.readTree(manifesto.getInputStream());
		}
		catch (IOException | RuntimeException erro) {
			throw new IllegalStateException("Não leu o manifesto dos termos (" + manifesto.getDescription() + "): " + erro.getMessage(), erro);
		}
		JsonNode documentos = raiz.get("documentos");
		if (documentos == null || !documentos.isArray()) {
			throw new IllegalStateException("O manifesto dos termos (" + manifesto.getDescription() + ") precisa de uma lista \"documentos\"");
		}
		var lidos = new ArrayList<Lido>();
		for (JsonNode item : documentos) {
			String codigo = texto(item, "codigo", manifesto);
			String versao = texto(item, "versao", manifesto);
			String titulo = texto(item, "titulo", manifesto);
			if (!CODIGO.matcher(codigo).matches() || !VERSAO.matcher(versao).matches()) {
				throw new IllegalStateException("Manifesto dos termos: código ou versão inválidos em \"" + codigo + "\" \"" + versao + "\"");
			}
			if (lidos.stream().anyMatch(l -> l.documento().codigo().equals(codigo))) {
				throw new IllegalStateException("Manifesto dos termos: o documento " + codigo + " aparece duas vezes");
			}
			String arquivo = arquivoDe(item, codigo, versao);
			byte[] conteudo;
			try {
				Resource recurso = manifesto.createRelative(arquivo);
				if (!recurso.exists()) {
					throw new IllegalStateException("Manifesto dos termos: o arquivo " + arquivo + " do documento " + codigo + " versão " + versao
							+ " não existe ao lado do manifesto (" + manifesto.getDescription() + ")");
				}
				conteudo = recurso.getInputStream().readAllBytes();
			}
			catch (IOException erro) {
				throw new IllegalStateException("Manifesto dos termos: não leu o arquivo " + arquivo + " do documento " + codigo, erro);
			}
			String calculado = hash(conteudo);
			JsonNode declarado = item.get("sha256");
			if (declarado != null && !(declarado.isString() && declarado.asString().equalsIgnoreCase(calculado))) {
				// Integridade jurídica: o manifesto fixa o hash do texto aceito; um arquivo que não confere derruba a subida
				throw new IllegalStateException(
						"Manifesto dos termos: o sha256 declarado de " + codigo + " versão " + versao + " não confere com o arquivo " + arquivo
								+ " (calculado " + calculado + ")");
			}
			JsonNode exige = item.get("exige_novo_aceite");
			lidos.add(new Lido(new DocumentoDeTermo(codigo, titulo, versao, exige != null && exige.asBoolean(false), calculado), arquivo));
		}
		return lidos;
	}

	private static String texto(JsonNode item, String campo, Resource manifesto) {
		JsonNode no = item.get(campo);
		if (no == null || !no.isString() || no.asString().isBlank()) {
			throw new IllegalStateException("Manifesto dos termos (" + manifesto.getDescription() + "): falta o campo \"" + campo + "\" num documento");
		}
		return no.asString();
	}

	private static String hash(byte[] conteudo) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(conteudo));
		}
		catch (java.security.NoSuchAlgorithmException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
