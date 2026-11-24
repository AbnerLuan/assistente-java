package br.com.confirmia.assistente.agentes;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.conversas.ExibicaoDeMensagem;
import br.com.confirmia.assistente.conversas.HistoricoMigrado;
import br.com.confirmia.assistente.conversas.RepositorioDeConversas;
import br.com.confirmia.assistente.nucleo.ArgumentosDoPython;
import br.com.confirmia.assistente.nucleo.PythonInt;
import br.com.confirmia.assistente.nucleo.PythonStr;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.webhook.Jids;
import tools.jackson.databind.JsonNode;

/**
 * A busca no histórico antigo (agentes.py:229-296): só da conversa, só o que já saiu da janela e veio depois do último LIMPAR,
 * com todos os termos, sem diferenciar maiúsculas nem acentos (a função SQLite {@code sem_acento}).
 */
@Component
public class BuscaNoHistorico {

	static final int LIMITE_PADRAO = 5;
	static final int LIMITE_MAXIMO = 10;
	private static final int MAXIMO_TERMOS = 10;
	private static final int CORTE_DO_TEXTO = 500;
	/** O teto da janela de db.contexto (JANELA_MAX + 20). */
	static final int TETO_DA_JANELA = 80;
	private static final DateTimeFormatter EXIBICAO = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm");

	private final RepositorioDeConversas conversas;
	private final HistoricoMigrado historico;

	BuscaNoHistorico(RepositorioDeConversas conversas, HistoricoMigrado historico) {
		this.conversas = conversas;
		this.historico = historico;
	}

	public String buscar(DadosDaConversa conversa, JsonNode entrada) {
		var args = ArgumentosDoPython.vincular("buscar_historico", List.of(ArgumentosDoPython.obrigatorio("termos"),
				ArgumentosDoPython.opcional("limite")), entrada);
		List<String> palavras = separar(PythonStr.de(args.get("termos")));
		if (palavras.size() > MAXIMO_TERMOS) {
			palavras = palavras.subList(0, MAXIMO_TERMOS);
		}
		if (palavras.isEmpty()) {
			throw new IllegalArgumentException("Informe ao menos uma palavra-chave em termos.");
		}
		int limite = args.containsKey("limite") ? preso(PythonInt.de(args.get("limite"))) : LIMITE_PADRAO;
		long id = conversa.id();
		// Só o que já saiu da janela: o que está nela o Claude já está vendo
		var atual = conversas.janela(id, TETO_DA_JANELA);
		long antesDe = atual.isEmpty() ? RepositorioDeConversas.MAIOR_ID : atual.getFirst().id();
		var achadas = conversas.buscarMensagens(id, palavras, antesDe, limite);
		if (achadas.isEmpty()) {
			return "Nenhuma mensagem antiga desta conversa tem todos estes termos: " + String.join(" ", palavras) + ".";
		}
		boolean grupo = conversa.grupo();
		// Só o histórico importado de MEU_JID pode ter blocos JSON; foi_migrada confere a conversa
		var limites = conversa.jid().equals(historico.meuJid()) ? historico.limitesDaMigracao() : null;
		var linhas = new ArrayList<String>();
		for (var m : achadas) {
			boolean migrada = historico.foiMigrada(m.id(), m.conversaId(), m.criadoEm(), limites);
			var exibicao = ExibicaoDeMensagem.paraExibicao(m.conteudo(), m.papel(), grupo, migrada);
			String quem;
			if (m.papel().equals("assistant")) {
				quem = "assistente";
			}
			else if (grupo) {
				String nome = Jids.limparNome(naoVazio(exibicao.autor(), m.autorNome()));
				quem = nome.isEmpty() ? "participante" : nome;
			}
			else {
				quem = "usuário";
			}
			String quando = m.criadoEm() != null && !m.criadoEm().isEmpty() ? momento(m.criadoEm()) : "sem data";
			String texto = PythonTexto.strip(exibicao.texto());
			if (PythonTexto.tamanho(texto) > CORTE_DO_TEXTO) {
				texto = PythonTexto.rstrip(texto.substring(0, texto.offsetByCodePoints(0, CORTE_DO_TEXTO))) + "…";
			}
			// Recuado: uma linha do texto antigo não se confunde com o começo de outro resultado
			linhas.add("- " + quando + ", " + quem + ": " + PythonTexto.recuarLinhas(texto));
		}
		return achadas.size() + " mensagem(ns) antiga(s), da mais recente para a mais antiga:\n" + String.join("\n", linhas);
	}

	/** {@code a or b or ""} do Python. */
	private static String naoVazio(String a, String b) {
		return a != null && !a.isEmpty() ? a : b != null ? b : "";
	}

	/** {@code max(1, min(10, n))}. */
	private static int preso(BigInteger n) {
		if (n.compareTo(BigInteger.valueOf(LIMITE_MAXIMO)) >= 0) {
			return LIMITE_MAXIMO;
		}
		return n.compareTo(BigInteger.ONE) <= 0 ? 1 : n.intValue();
	}

	/** O {@code str.split()} do Python: separa em qualquer espaço Unicode, sem itens vazios. */
	private static List<String> separar(String texto) {
		var palavras = new ArrayList<String>();
		int inicio = -1;
		for (int i = 0; i < texto.length(); i++) {
			if (PythonTexto.espaco(texto.charAt(i))) {
				if (inicio >= 0) {
					palavras.add(texto.substring(inicio, i));
					inicio = -1;
				}
			}
			else if (inicio < 0) {
				inicio = i;
			}
		}
		if (inicio >= 0) {
			palavras.add(texto.substring(inicio));
		}
		return palavras;
	}

	private static String momento(String criadoEm) {
		try {
			return LocalDateTime.parse(criadoEm).format(EXIBICAO);
		}
		catch (DateTimeParseException invalido) {
			throw new IllegalArgumentException("Invalid isoformat string: " + PythonTexto.repr(criadoEm));
		}
	}
}
