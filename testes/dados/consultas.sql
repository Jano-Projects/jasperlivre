SELECT A.CODIGO, A.NOME AS CLIENTE, SUM(B.VALOR) TOTAL FROM CLIENTES A, PEDIDOS B WHERE A.CODIGO = B.CLIENTE(+) AND B.DATA >= $P{INI} AND B.DATA < $P{FIM} + 1 GROUP BY A.CODIGO, A.NOME ORDER BY A.NOME
;;;
SELECT p.id, c.nome "Nome do Cliente", p.valor * 1.1 AS com_taxa FROM pedidos p INNER JOIN clientes c ON c.id = p.cliente_id LEFT OUTER JOIN vendedores v ON (v.id = p.vendedor_id AND v.ativo = 'S') WHERE (p.situacao IN ('A','B') OR p.situacao IS NULL) AND NOT EXISTS (SELECT 1 FROM cancelados x WHERE x.id = p.id) ORDER BY p.id DESC
;;;
SELECT /*+ INDEX(n IX1) */ n.numero, -- número, da nota
  n.emissao, 'FROM x WHERE, y' texto,
  CASE WHEN n.tipo = 1 THEN 'Entrada' WHEN n.tipo = 2 THEN 'Saída, ''normal''' ELSE NULL END tipo_nota,
  (SELECT MAX(i.valor) FROM itens i WHERE i.nota = n.id AND i.valor > 0) maior
FROM notas n
/* filtro: AND n.x = 1 */
WHERE n.empresa = $P{EMPRESA} -- a empresa
  AND n.emissao BETWEEN $P{INI} AND $P{FIM}
  AND ($P{CLI} IS NULL OR n.cliente = $P{CLI})
ORDER BY n.numero
;;;
WITH base AS (SELECT id, valor FROM t WHERE valor > 0), soma AS (SELECT SUM(valor) s FROM base) SELECT b.id, b.valor, s.s FROM base b CROSS JOIN soma s WHERE b.id > 10
;;;
SELECT a.x FROM a UNION ALL SELECT b.x FROM b WHERE b.y = 1 ORDER BY 1
;;;
SELECT DISTINCT e.EMPRESA, e.FILIAL, TO_CHAR(e.EMISSAO, 'DD/MM/YYYY') EMISSAO, NVL(e.VALOR, 0) VALOR, ROW_NUMBER() OVER (PARTITION BY e.EMPRESA ORDER BY e.EMISSAO, e.FILIAL) SEQ FROM PEDIDOS e, CLIENTES c WHERE e.CLIENTE = c.CLIENTE AND e.EMISSAO >= TO_DATE(SUBSTR(TRIM($P{DATA_INI}),1,10),'DD/MM/YYYY') AND e.EMISSAO < TO_DATE(SUBSTR(TRIM($P{DATA_FIM}),1,10),'DD/MM/YYYY') + 1 $P!{FILTRO}
;;;
SELECT * FROM pedidos p WHERE $X{IN, p.situacao, SITUACOES} AND $X{BETWEEN, p.data, INI, FIM} AND p.nome LIKE '%' || $P{NOME} || '%'
;;;
SELECT t.a, t.b FROM (SELECT a, b FROM interno WHERE c = 1 ORDER BY a) t WHERE ROWNUM <= 10
;;;
SELECT LEVEL, LPAD(' ', 2*LEVEL) || nome arvore FROM contas START WITH pai IS NULL CONNECT BY PRIOR id = pai ORDER SIBLINGS BY nome
;;;
select first 10 skip 5 c.nome, extract(year from c.nascimento) ano from clientes c where c.ativo = 1
;;;
SELECT TOP 10 [Nome Completo] AS nome, c.[Valor Total] valor FROM [dbo].[Clientes] c WITH (NOLOCK) WHERE c.ativo = 1
;;;
SELECT `c`.`nome`, count(*) qtd FROM `clientes` c JOIN pedidos p USING (cliente_id) WHERE c.uf = 'SP' GROUP BY `c`.`nome` HAVING count(*) > 1 AND sum(p.valor) > 10 LIMIT 10 OFFSET 5
;;;
SELECT c.nome::text, p.valor::numeric(10,2) AS valor FROM clientes c LEFT JOIN LATERAL (SELECT valor FROM pedidos WHERE cliente = c.id LIMIT 1) p ON true WHERE c.nome ILIKE $P{N} AND c.id = ANY(ARRAY[1,2,3])
;;;
SELECT A.CODIGO
     , A.NOME
     , B.CIDADE
  FROM CLIENTES A
  LEFT JOIN CIDADES B
    ON B.CODIGO = A.CIDADE
 WHERE 1 = 1
   AND A.ATIVO = 'S'
   AND (A.UF = 'SP' AND A.TIPO <> 'X' OR A.UF = 'RJ' AND (A.TIPO = 'Y' OR A.TIPO = 'Z'))
   AND NOT (A.BLOQUEADO = 'S')
   AND A.LIMITE != 0
;;;
SELECT nome FROM clientes
;;;
SELECT c.ação, c."DATA EMISSÃO" FROM situações c WHERE c.descrição = 'não' AND c.x > -5
;;;
SELECT a.id, b.id, c.id FROM a JOIN b ON b.a = a.id JOIN c ON c.b = b.id WHERE a.id > 1 OR c.id < 5
;;;
SELECT a.id ident, a.dt FROM a WHERE a.dt BETWEEN DATE '2026-01-01' AND DATE '2026-12-31' AND a.id NOT IN (1, 2) AND a.nm NOT LIKE 'X%' AND a.z IS NOT NULL AND a.w BETWEEN 1 AND 2 OR a.k = 1;
;;;
SELECT SUM(CASE WHEN x.t = 'A' THEN x.v ELSE 0 END) a, SUM(DECODE(x.t, 'B', x.v, 0)) b, x.m FROM mov x GROUP BY x.m, x.t ORDER BY 3, 1
;;;
SELECT p.* , c.nome FROM p, c WHERE p.c = c.id
;;;
SELECT x.m, x.t, x.v FROM mov x ORDER BY 3, 1
;;;
SELECT x.m, x.v * 2 dobro, x.t FROM mov x WHERE x.m > 0 ORDER BY dobro DESC, x.t
;;;
SELECT c.nome, sum(c.v) total FROM c GROUP BY 1 ORDER BY total
;;;
SELECT c.nome, c.uf FROM [dbo].[Clientes] c INNER JOIN [Ped idos] p ON p.c = c.id WHERE c.[Nome Completo] = 'x'
;;;
SELECT c.nome FROM clientes c WITH (NOLOCK) INNER JOIN pedidos p WITH(NOLOCK) ON p.c = c.id WHERE c.ativo = 1
;;;
SELECT c.nome FROM clientes AS c (NOLOCK), pedidos p WHERE c.ativo = 1
;;;
SELECT a.x, b.y FROM a a, b b WHERE a.id = b.id AND a.d = $P{D} AND b.y > (SELECT AVG(y) FROM b) ORDER BY a.x
;;;
SELECT a.x FROM esq.tabela@link a WHERE a.id = 1
;;;
SELECT a.x FROM a WHERE a.t = 'it''s AND x' AND a.u = q'[it's]' AND a.k = 1
;;;
SELECT a.x FROM a WHERE a.t = 1 FOR UPDATE
;;;
SELECT a.x FROM a WHERE a.t = 1 -- fim
;;;
SELECT a.x FROM a -- fim
;;;
SELECT a.x FROM a GROUP BY a.x HAVING COUNT(*) > 1
;;;
SELECT TRIM(LEADING '0' FROM a.x) y, EXTRACT(MONTH FROM a.d) m FROM a WHERE EXTRACT(YEAR FROM a.d) = 2026 AND SUBSTRING(a.x FROM 1 FOR 2) = 'ab'
;;;
SELECT c.nome, c.uf, sum(c.v) total FROM c GROUP BY 1, 2 ORDER BY 2, 1
;;;
SELECT TOP 10 [Nome Completo] AS nome, c.[Valor Total] valor FROM [dbo].[Clientes] c WITH (NOLOCK) WHERE c.ativo = 1
;;;
SELECT c.nome::text, d.uf::varchar(2), c.v::int AS v FROM c, d WHERE c.ID::int = 3
;;;
SELECT x.a, y.b FROM TABLE(func(1, 2)) x, y@lk.dominio.com y WHERE x.a = y.b
