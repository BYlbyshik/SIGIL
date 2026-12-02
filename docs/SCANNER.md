# How SIGIL reads a symbol

Four circular markers establish the position and orientation of the symbol. Their centers let the scanner correct perspective before it interprets any of the marks inside the data area.

## From camera frame to text

1. **Acquire.** CameraX `ImageAnalysis` keeps the latest frame. The camera controller copies the luminance plane using the reported row and pixel strides, applies the camera rotation and closes the image proxy in a `finally` block. Analysis runs on a dedicated thread.
2. **Locate.** Aiming uses a preview with a longest side of up to 1,200 px. For decoding, the scanner searches an image up to 1,600 px on its longest side. Otsu and adaptive Gaussian thresholds expose the nested dark, light and dark contours of each marker. A radial detector supplies additional candidates when needed.
3. **Rectify.** The scanner checks relative areas, center offsets, roundness, scale and the convex quadrilateral formed by four candidates. It limits the number of groups and the search time. The resulting homography maps the decoded source image into a 1024 × 1024 canvas. The reader tries four rotations. Mirrored symbols are outside the supported orientations.
4. **Sample.** Gentle Gaussian filtering reduces high-frequency noise. Local contrast enhancement (CLAHE) and adaptive thresholding help under uneven lighting. ASTER, PRISM and FLOW use cell centers. MAZE and WEAVE compare samples on both possible line paths. A recently successful style, density and correction profile gets tested first on the next frame.
5. **Verify.** Reed–Solomon correction runs before the reader checks the page header, lengths, index and CRC-32. Once a bundle is complete, the app verifies its identifier, the envelope's SHA-256 trailer and any Ed25519 signature. Opening private text also requires the password and a valid GCM tag. The byte layouts are described in the [format specification](FORMAT.md).

Importing a JPEG or PNG uses direct grayscale decoding in OpenCV. The scanner rejects encoded inputs over 32 MiB and images over 100 million pixels. Above 25 million pixels it requests reduced-resolution decoding. Perspective correction uses the decoded source resolution, preserving detail that would be lost if the 1,600 px search image were used for both steps.

## Focus and capture

Automatic capture measures Laplacian variance in the rectified central region for sharpness, along with contrast, exposure and frame-to-frame motion. Once autofocus settles and the symbol is steady, CameraX takes a still with `CAPTURE_MODE_MAXIMIZE_QUALITY`. If that still cannot be decoded, the reader can try the best preview frame and up to three sharp frames from the recent sequence. Temporal decoding can average two aligned frames when their marker displacement is small. A large movement prevents the frames from being combined. The library uses the bundle identifier to recognize a repeated scan.

The camera screen supports tap-to-focus, front or rear camera selection, torch on supported cameras and exposure compensation within the device's reported range. The 250, 350 and 700 ms analysis intervals control how often the scanner evaluates the preview. All frame processing runs on the device.

## Reading ornaments on curved displays

A single homography describes a flat surface. On a curved display, all four markers can align while the linework between them still bows. MAZE and WEAVE provide an additional reference because both bit values meet at the same four edge midpoints of a cell.

When ordinary sampling fails, the reader estimates an initial deformation from the outer ring. It fits a smooth, eight-coefficient displacement field while keeping the four marker centers fixed, then refines a 17 × 17 mesh if needed. The image supplies the shared line endpoints and light areas that guide this fit. The recovered bits undergo the same integrity checks as a flat symbol.

## Reading a bent print

The four markers locate the symbol on the page. A crease or curl can still move the marks inside it by several cells. The reader first tries the ordinary perspective correction. If that fails on a still image, SIGIL 1.0.1 uses the printed pattern itself for a second measurement.

- **Dots, diamonds and strokes.** The scanner finds the centers of individual marks. It estimates the local spacing and direction from nearby pairs, then assigns grid coordinates to marks that agree with their neighbors.
- **Continuous linework.** The scanner measures how the repeating pattern shifts horizontally and vertically across the image. These two displacement fields guide the sampling positions back to the printed lines.

The optical header helps align the recovered grid. A candidate still has to pass the normal packet checks. The stored-photo regression test checks the reconstructed envelope as well.

## Release verification

SIGIL 1.0.0 passed 11 JVM tests and eight instrumented tests on a Pixel 11 running Android 17. The optical matrix covered 40 combinations across five styles, four grid sizes (49, 65, 81 and 97) and two output sizes (640 and 1024 px), each rotated by 23°. Separate cases covered perspective, lighting gradients, noise, small occlusions, focus rejection and malformed images. The UI test exercised creation, library storage, an incorrect password, a successful unlock and the camera screen.

The release run also decoded two photographs of codes displayed on a curved monitor. The figures below are individual decode times for those stored photographs, excluding autofocus and shutter time.

| Photograph | Grid | Decode time | Corrected bytes |
| --- | ---: | ---: | ---: |
| MAZE | 49 | 470 ms | 0 |
| WEAVE | 49 | 207 ms | 1 |

Both recovered envelopes passed the CRC, bundle ID and SHA-256 checks. Optical results depend on the scene. Clipped markers, strong glare, blown highlights and motion blur can remove information the reader needs. Keeping all four markers in view and enough pixels across the fine linework matters especially for MAZE and WEAVE.

### Printed sheets in version 1.0.1

The Pixel 11 test replayed ten full-frame photographs of two prints under different bends, viewing angles and lighting. Version 1.0.0 recovered neither print from any of the ten photographs. Version 1.0.1 recovered the same verified message from all six views of the ASTER sheet and a second verified message from all four views of the MAZE sheet. Reading a stored photograph took 122–195 ms on the device. Both curved-monitor photographs also decoded in this release.

## Implementation references

- [OpenCV contour hierarchy](https://docs.opencv.org/4.13.0/d9/d8b/tutorial_py_contours_hierarchy.html)
- [CameraX image analysis](https://developer.android.com/media/camera/camerax/analyze)
- [Android document selection and the Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files)
- [AndroidX Test release notes](https://developer.android.com/jetpack/androidx/releases/test)
