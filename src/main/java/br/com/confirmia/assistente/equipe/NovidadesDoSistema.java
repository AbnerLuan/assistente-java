package br.com.confirmia.assistente.equipe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Spec H (Atualizações): lê o {@code novidades.md} empacotado na imagem (uma entrada por PR, a mais recente em cima) e entrega as entradas já separadas. Uma entrada com o formato
 * quebrado é descartada e registrada no log; as outras seguem, e o arquivo ausente ou ilegível dá lista vazia, nunca erro na rota. O arquivo não muda com o processo no ar, então a
 * leitura é feita uma vez.
 */
@Component
public class NovidadesDoSistema {

	private static final Logger log = LoggerFactory.getLogger(NovidadesDoSistema.class);
	static final String ARQUIVO = "novidades.md";
	static final int MAXIMO_DE_LINHAS = 4;
	private static final Pattern CABECALHO = Pattern.compile("^##\\s+(\\d{4}-\\d{2}-\\d{2})\\s+[—–-]\\s+(.*\\S)\\s*$");
	private static final Pattern SEPARADOR_DE_DESTINATARIOS = Pattern.compile("[,;|/]|\\se\\s");
	private static final Pattern PR = Pattern.compile("^<!--\\s*pr:\\s*(\\d+)\\s*-->$");

	/**
	 * Uma entrada da lista; {@code pr} é nulo quando o comentário não existe. {@code numero} é a posição contando da mais antiga (a última do arquivo é 1) entre as entradas válidas: como
	 * as novas entram sempre em cima, o número de uma entrada não muda quando outras chegam. Uma entrada descartada não ocupa número.
	 */
	public record Entrada(LocalDate data, String titulo, List<String> para, List<String> linhas, @Nullable String oQueFazer, @Nullable Integer pr, int numero) {
	}

	/** O que o arquivo deu: as entradas válidas na ordem do arquivo e uma mensagem por entrada descartada. */
	public record Leitura(List<Entrada> entradas, List<String> erros) {
	}

	private volatile @Nullable Leitura lida;

	public Leitura entradas() {
		var atual = lida;
		if (atual == null) {
			atual = lerDoArquivo();
			lida = atual;
		}
		return atual;
	}

	private Leitura lerDoArquivo() {
		try (var in = new ClassPathResource(ARQUIVO).getInputStream()) {
			var leitura = ler(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			leitura.erros().forEach(e -> log.error("{}: {}", ARQUIVO, e));
			return leitura;
		}
		catch (IOException | RuntimeException e) {
			log.error("{}: não deu para ler o arquivo ({})", ARQUIVO, e.getClass().getSimpleName());
			return new Leitura(List.of(), List.of("arquivo ilegível"));
		}
	}

	/** Separa o texto em entradas; nunca lança por conteúdo. */
	public static Leitura ler(String texto) {
		var entradas = new ArrayList<Entrada>();
		var erros = new ArrayList<String>();
		if (texto == null) {
			return new Leitura(entradas, erros);
		}
		var blocos = new ArrayList<List<String>>();
		List<String> atual = null;
		for (String linha : texto.replace("\r\n", "\n").split("\n", -1)) {
			if (linha.startsWith("## ")) {
				atual = new ArrayList<>();
				blocos.add(atual);
			}
			if (atual != null) {
				atual.add(linha.strip());
			}
		}
		for (var bloco : blocos) {
			var erro = new ArrayList<String>();
			var entrada = entrada(bloco, erro);
			if (entrada != null) {
				entradas.add(entrada);
			}
			else {
				erros.add("entrada \"" + bloco.get(0) + "\" descartada: " + erro.get(0));
			}
		}
		var numeradas = new ArrayList<Entrada>();
		for (int i = 0; i < entradas.size(); i++) {
			var e = entradas.get(i);
			numeradas.add(new Entrada(e.data(), e.titulo(), e.para(), e.linhas(), e.oQueFazer(), e.pr(), entradas.size() - i));
		}
		return new Leitura(numeradas, erros);
	}

	private static @Nullable Entrada entrada(List<String> bloco, List<String> erro) {
		var cabecalho = CABECALHO.matcher(bloco.get(0));
		if (!cabecalho.matches()) {
			erro.add("o título precisa ser \"## AAAA-MM-DD — Título\"");
			return null;
		}
		LocalDate data;
		try {
			data = LocalDate.parse(cabecalho.group(1));
		}
		catch (DateTimeParseException e) {
			erro.add("data inválida");
			return null;
		}
		List<String> para = null;
		@Nullable
		String oQueFazer = null;
		@Nullable
		Integer pr = null;
		var linhas = new ArrayList<String>();
		for (String linha : bloco.subList(1, bloco.size())) {
			var minuscula = linha.toLowerCase(Locale.ROOT);
			var numero = PR.matcher(linha);
			if (numero.matches()) {
				pr = Integer.valueOf(numero.group(1));
			}
			else if (minuscula.startsWith("- para:")) {
				para = destinatarios(linha.substring("- para:".length()));
				if (para.isEmpty()) {
					erro.add("\"Para\" precisa ser clientes e/ou equipe");
					return null;
				}
			}
			else if (minuscula.startsWith("- o que fazer:")) {
				var texto = linha.substring("- o que fazer:".length()).strip();
				oQueFazer = texto.isEmpty() ? null : texto;
			}
			else if (linha.startsWith("- ") && linha.length() > 2) {
				linhas.add(linha.substring(2).strip());
			}
		}
		if (para == null) {
			erro.add("falta a linha \"- Para:\"");
			return null;
		}
		if (linhas.isEmpty()) {
			erro.add("falta ao menos uma linha de efeito");
			return null;
		}
		return new Entrada(data, cabecalho.group(2).strip(), para, List.copyOf(linhas), oQueFazer, pr, 0);
	}

	/** "clientes", "equipe" ou os dois ("clientes, equipe" ou "clientes e equipe"); qualquer outra palavra invalida a linha. */
	private static List<String> destinatarios(String valor) {
		var saida = new ArrayList<String>();
		for (String parte : SEPARADOR_DE_DESTINATARIOS.split(valor.toLowerCase(Locale.ROOT), -1)) {
			var p = parte.strip();
			if (p.isEmpty()) {
				continue;
			}
			if (!p.equals("clientes") && !p.equals("equipe")) {
				return List.of();
			}
			if (!saida.contains(p)) {
				saida.add(p);
			}
		}
		return saida;
	}
}
