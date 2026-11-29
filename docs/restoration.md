# Restoration pipeline (Part 2)

Owner: Shokor · Status: filters and contour reconstruction done; recovery sweep next.

## Idea

A restoration is an ordered list of `FilterStep`s. The same list is run on the image
**and** stored as the filter log, so the log can never disagree with what was applied.

```java
List<FilterStep> steps = List.of(FilterStep.median(3), FilterStep.gaussian(3, 0.8));
Restorer.restore(Path.of("poisoned.png"), Path.of("restored.png"), steps); // files
Mat out = Restorer.apply(bgr, steps);                                      // in memory; caller releases out
```

## Operations

| Name | Parameters | Purpose | Output |
|---|---|---|---|
| `GAUSSIAN` | `ksize` (odd ≥ 1), `sigma` (≥ 0, 0 = from ksize) | smooth Gaussian-like noise | BGR |
| `MEDIAN` | `ksize` (odd ≥ 3) | remove impulse / sparse noise | BGR |
| `BILATERAL` | `diameter`, `sigmaColor`, `sigmaSpace` | 3rd baseline: smooths but keeps edges | BGR |
| `JPEG` | `quality` (1–100) | 3rd baseline: re-compression drops high frequencies | BGR |
| `SOBEL` | `ksize` (odd) | gradient magnitude ½·\|dx\| + ½·\|dy\| | grey |
| `LAPLACIAN` | `ksize` (odd) | absolute second derivative | grey |
| `OTSU_THRESHOLD` | — | edge map → binary mask, automatic threshold | grey mask |
| `OPEN` | `ksize` | remove residual speckle (elliptical kernel) | mask |
| `CLOSE` | `ksize` | seal broken contours (elliptical kernel) | mask |

Typical silhouette pipeline: `MEDIAN 3 → SOBEL 5 → OTSU_THRESHOLD → CLOSE 5 → OPEN 3`.
Close before open, and use a Sobel kernel ≥ 5: a 3×3 Sobel edge is only 2 px wide and a
3×3 opening erases it.

## Database mapping (`docs/database-schema.md`)

For each step at list index `i`, one `filter_operations` row:
`sequence_number = i + 1`, `operation_name = step.operation()`,
`parameters_json = step.parametersJson()` (keys sorted, e.g. `{"ksize":5,"sigma":1.5}`).

## Verify

```
java_code/mvnw -f java_code/pom.xml test
```

`RestorerTest` checks: median beats Gaussian on salt-and-pepper noise, Gaussian halves
Gaussian noise, every denoiser keeps size/type and leaves the input untouched, the edge →
mask pipeline recovers a rectangle's outline, log JSON is stable, file round trip, and
invalid parameters are rejected.

## Next

- Recovery test + parameter sweep: run each restored image through the Python `detect`
  worker; table of kernel size vs recovery rate vs SSIM to the clean image; pick the
  operating point.
- Diagnosis signals: high-frequency energy and label stability under mild blur.
