package br.com.confirmia.assistente.base.equipe.cadastral;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cadastral.RepositorioDosDados.Autor;
import br.com.confirmia.assistente.base.equipe.cadastral.RepositorioDosDados.Vigente;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.DadosNoAsaas;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;

/**
 * Os dados cadastrais do cliente (spec D, D1): ler a vigente, salvar uma versão nova e o histórico da equipe. Salvar mescla o pedido sobre a vigente (campo ausente = mantém; campo
 * vazio = limpa), valida, e grava a ficha inteira numa instrução só do banco, que também copia razão social, documento e e-mail de cobrança para {@code equipe.conta} (D8). Salvar o
 * mesmo conteúdo não cria versão. Duas gravações ao mesmo tempo: a perdedora relê e repete uma vez. Versão nova de cliente ligado ao Asaas dispara a atualização lá; se falhar, a versão
 * fica e a pendência é marcada. Log só com ids e nomes de campo.
 */
@Component
@NoPerfilAtendimento
public class DadosCadastrais {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final int TENTATIVAS = 2;

	private final RepositorioDosDados repositorio;
	private final Clock relogio;
	private final ObjectProvider<DadosNoAsaas> asaas;

	DadosCadastrais(RepositorioDosDados repositorio, Clock relogio, ObjectProvider<DadosNoAsaas> asaas) {
		this.repositorio = repositorio;
		this.relogio = relogio;
		this.asaas = asaas;
	}

	/** O resultado de um salvamento: a ficha como ficou e se criou versão. */
	public record Salvo(Map<String, Object> visao, boolean versaoCriada) {
	}

	/**
	 * A ficha vigente do cliente do contexto. {@code completa} false (usuário que não é o responsável) devolve só o nome do negócio, sem "completo", sem "faltando" e sem a D6.
	 */
	public Map<String, Object> doCliente(long clienteId, boolean completa, boolean somenteLeitura) {
		Vigente v = vigenteOuFalha(clienteId);
		var saida = visao(v, completa);
		saida.put("somente_leitura", somenteLeitura);
		return saida;
	}

	/** O que falta na ficha vigente de cada cliente, numa leitura só (a lista da equipe); cliente sem versão falta tudo e fica de fora do mapa. */
	public Map<Long, List<String>> faltandoDosClientes() {
		return ContextoDoCliente.naCamadaDaEquipe(repositorio::faltandoDosClientes);
	}

	/** A ficha vigente, o histórico e a situação no Asaas, para a ficha da equipe. {@code 404} se o cliente não existe. */
	public Map<String, Object> daEquipe(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (!repositorio.existe(clienteId)) {
				throw new ErroHttp(404, "Cliente não encontrado");
			}
			var saida = visao(vigenteOuFalha(clienteId), true);
			var historico = new ArrayList<Map<String, Object>>();
			var versoes = repositorio.historico(clienteId);
			for (int i = 0; i < versoes.size(); i++) {
				var v = versoes.get(i);
				var item = new LinkedHashMap<String, Object>();
				item.put("versao", v.versao());
				item.put("criado_em", v.criadoEm());
				item.put("alterado_por_tipo", v.alteradoPorTipo());
				item.put("alterado_por_id", v.alteradoPorId());
				item.put("alterado_por_login", v.alteradoPorLogin());
				item.put("origem", v.origem());
				item.put("campos_alterados", RepositorioDosDados.camposAlterados(v.dados(), i + 1 < versoes.size() ? versoes.get(i + 1).dados() : null));
				item.put("dados", v.dados());
				historico.add(item);
			}
			saida.put("historico", historico);
			var conta = repositorio.contaNoAsaas(clienteId);
			var noAsaas = new LinkedHashMap<String, Object>();
			noAsaas.put("ligado", conta.map(c -> c.asaasClienteId() != null).orElse(false));
			noAsaas.put("pendente", conta.map(RepositorioDosDados.ContaNoAsaas::pendente).orElse(false));
			saida.put("asaas", noAsaas);
			return saida;
		});
	}

	/** Salva pelo próprio cliente (o contexto é o dele); quem chama já conferiu que é o responsável e que não é "ver como". */
	public Salvo salvarDoCliente(long clienteId, Map<String, @Nullable String> pedido, long usuarioId, List<Object> loc) {
		return salvar(clienteId, pedido, Autor.cliente(usuarioId), loc);
	}

	/** Salva pela equipe, na camada dela, sem a trava da D6. {@code 404} se o cliente não existe. */
	public Salvo salvarDaEquipe(long clienteId, Map<String, @Nullable String> pedido, long membroId, List<Object> loc) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (!repositorio.existe(clienteId)) {
				throw new ErroHttp(404, "Cliente não encontrado");
			}
			return salvar(clienteId, pedido, Autor.equipe(membroId), loc);
		});
	}

	private Salvo salvar(long clienteId, Map<String, @Nullable String> pedido, Autor autor, List<Object> loc) {
		for (int tentativa = 1; tentativa <= TENTATIVAS; tentativa++) {
			Vigente atual = vigenteOuFalha(clienteId);
			var ficha = new LinkedHashMap<String, @Nullable String>(atual.dados());
			ficha.putAll(pedido);
			if ("fisica".equals(ficha.get("tipo_pessoa"))) {
				// pessoa física: o CPF é o próprio documento, não se guarda duas vezes
				ficha.put("responsavel_cpf", null);
			}
			var erros = new Erros();
			RegrasDosDados.validar(ficha, Set.copyOf(pedido.keySet()), erros, loc);
			erros.lancarSeHouver();
			var gravacao = repositorio.gravar(clienteId, ficha, atual.versao(), autor, agora());
			switch (gravacao.resultado()) {
				case "gravada" -> {
					LOG.info("Dados cadastrais do cliente {}: versão {} gravada por {} {} (campos {})", clienteId, gravacao.versao(), autor.tipo(), autor.id(),
							RepositorioDosDados.camposAlterados(ficha, atual.dados()));
					atualizarNoAsaas(clienteId, autor.tipo().equals("equipe"));
					return new Salvo(visaoDepois(clienteId), true);
				}
				case "sem_mudanca" -> {
					return new Salvo(visaoDepois(clienteId), false);
				}
				case "bloqueada" -> throw new ErroHttp(409, "documento_bloqueado");
				case "conflito" -> LOG.info("Dados cadastrais do cliente {}: conflito de versão (tentativa {})", clienteId, tentativa);
				default ->
					throw new ErroHttp(autor.tipo().equals("equipe") ? 404 : 403, autor.tipo().equals("equipe") ? "Cliente não encontrado" : "somente_leitura");
			}
		}
		throw new ErroHttp(409, "conflito_de_versao");
	}

	private Map<String, Object> visaoDepois(long clienteId) {
		var saida = visao(vigenteOuFalha(clienteId), true);
		saida.put("somente_leitura", false);
		return saida;
	}

	private void atualizarNoAsaas(long clienteId, boolean daEquipe) {
		DadosNoAsaas servico = asaas.getIfAvailable();
		if (servico == null) {
			return;
		}
		Runnable trabalho = () -> {
			try {
				servico.atualizarAposVersaoNova(clienteId);
			}
			catch (RuntimeException falha) {
				// a versão já está gravada: a falha nunca desfaz nem derruba o salvamento
				LOG.warn("A atualização do cliente {} no Asaas falhou ({})", clienteId, falha.getClass().getSimpleName());
			}
		};
		if (daEquipe) {
			trabalho.run();
		}
		else {
			// A camada da equipe não se abre dentro da sessão do cliente: a atualização roda à parte, sem o contexto do pedido (e sem segurar a resposta do cliente por causa do Asaas)
			Thread.ofVirtual().name("dados-no-asaas-" + clienteId).start(trabalho);
		}
	}

	private Vigente vigenteOuFalha(long clienteId) {
		Vigente v = repositorio.vigente(clienteId);
		if (v == null) {
			throw new ErroHttp(403, "somente_leitura");
		}
		return v;
	}

	private OffsetDateTime agora() {
		return OffsetDateTime.now(relogio);
	}

	private static Map<String, Object> visao(Vigente v, boolean completa) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("versao", v.versao() == 0 ? null : v.versao());
		saida.put("atualizado_em", v.criadoEm());
		if (!completa) {
			var so = new LinkedHashMap<String, @Nullable String>();
			so.put("nome_do_negocio", v.dados().get("nome_do_negocio"));
			saida.put("dados", so);
			return saida;
		}
		saida.put("dados", v.dados());
		var faltando = RegrasDosDados.faltando(v.dados());
		saida.put("completo", faltando.isEmpty());
		saida.put("faltando", faltando);
		saida.put("pode_trocar_documento", !v.pagamentoConfirmado());
		return saida;
	}
}
